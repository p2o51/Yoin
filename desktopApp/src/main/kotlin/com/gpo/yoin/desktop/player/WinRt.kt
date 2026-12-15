package com.gpo.yoin.desktop.player

import com.sun.jna.Function
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.PointerByReference
import java.security.MessageDigest
import java.util.UUID

/**
 * Just enough WinRT for [WindowsMediaControls], over JNA and combase.dll (no native code of Yoin's, no toolchain):
 * activation factories, HSTRINGs, and calls through a COM object's vtable by slot number. Slot numbers come from the
 * Windows SDK's IDL (checked against Wine's include/windows.media.idl): IUnknown takes 0–2, IInspectable 3–5, so an
 * interface's own first method is slot 6. Windows x64 only (one calling convention).
 */
internal object WinRt {
    const val S_OK = 0
    const val E_NOINTERFACE = 0x80004002.toInt()
    const val RO_INIT_MULTITHREADED = 1

    @Suppress("FunctionName")
    interface Combase : Library {
        fun RoInitialize(initType: Int): Int
        fun RoGetActivationFactory(activatableClassId: Pointer?, iid: Pointer, factory: PointerByReference): Int
        fun RoActivateInstance(activatableClassId: Pointer?, instance: PointerByReference): Int
        fun WindowsCreateString(sourceString: WString?, length: Int, string: PointerByReference): Int
        fun WindowsDeleteString(string: Pointer?): Int
        fun WindowsGetStringRawBuffer(string: Pointer?, length: com.sun.jna.ptr.IntByReference): Pointer?
    }

    val combase: Combase by lazy { Native.load("combase", Combase::class.java) }

    /** A GUID as Windows lays it out (Data1–3 little-endian, Data4 as is). */
    fun guidBytes(uuid: UUID): ByteArray {
        val msb = uuid.mostSignificantBits
        val lsb = uuid.leastSignificantBits
        val out = ByteArray(16)
        val d1 = (msb ushr 32).toInt()
        val d2 = (msb ushr 16).toInt() and 0xFFFF
        val d3 = msb.toInt() and 0xFFFF
        for (i in 0 until 4) out[i] = (d1 ushr (8 * i)).toByte()
        for (i in 0 until 2) out[4 + i] = (d2 ushr (8 * i)).toByte()
        for (i in 0 until 2) out[6 + i] = (d3 ushr (8 * i)).toByte()
        for (i in 0 until 8) out[8 + i] = (lsb ushr (8 * (7 - i))).toByte()
        return out
    }

    fun guid(s: String): Memory = Memory(16).apply { write(0, guidBytes(UUID.fromString(s)), 0, 16) }

    /** The 16 bytes at [p] are [uuid] (a REFIID handed to QueryInterface). */
    fun isGuid(p: Pointer?, uuid: UUID): Boolean = p != null && p.getByteArray(0, 16).contentEquals(guidBytes(uuid))

    /**
     * The IID of a parameterized interface (WinRT type system: a UUID v5 of its signature under the WinRT pinterface
     * namespace), e.g. `pinterface({faa585ea-…};string)` for IIterable<HSTRING>.
     */
    fun parameterizedIid(signature: String): UUID {
        val ns = "11f47ad5-7b73-42c0-abae-878b1e16adee"
        val nsBytes = UUID.fromString(ns).let { u ->
            ByteArray(16) { i -> ((if (i < 8) u.mostSignificantBits else u.leastSignificantBits) ushr (8 * (7 - i % 8))).toByte() }
        }
        val hash = MessageDigest.getInstance("SHA-1").digest(nsBytes + signature.toByteArray(Charsets.UTF_8))
        hash[6] = ((hash[6].toInt() and 0x0F) or 0x50).toByte()
        hash[8] = ((hash[8].toInt() and 0x3F) or 0x80).toByte()
        var msb = 0L
        var lsb = 0L
        for (i in 0 until 8) msb = (msb shl 8) or (hash[i].toLong() and 0xFF)
        for (i in 8 until 16) lsb = (lsb shl 8) or (hash[i].toLong() and 0xFF)
        return UUID(msb, lsb)
    }

    /** A WinRT HSTRING for [s] (null for ""); free it with [deleteString]. */
    fun string(s: String): Pointer? {
        if (s.isEmpty()) return null
        val out = PointerByReference()
        check(combase.WindowsCreateString(WString(s), s.length, out), "WindowsCreateString")
        return out.value
    }

    /** An HSTRING's UTF-16 buffer and its length in chars. */
    fun combaseBuffer(h: Pointer?, length: com.sun.jna.ptr.IntByReference): Pointer? = combase.WindowsGetStringRawBuffer(h, length)

    fun deleteString(h: Pointer?) {
        if (h != null) combase.WindowsDeleteString(h)
    }

    inline fun <T> withString(s: String, block: (Pointer?) -> T): T {
        val h = string(s)
        try {
            return block(h)
        } finally {
            deleteString(h)
        }
    }

    /** The activation factory of runtime class [classId] as interface [iid]. */
    fun factory(classId: String, iid: String): ComPtr = withString(classId) { h ->
        val out = PointerByReference()
        check(combase.RoGetActivationFactory(h, guid(iid), out), "RoGetActivationFactory($classId)")
        ComPtr(out.value)
    }

    /** A new instance of runtime class [classId] (its default constructor), as its default interface's IInspectable. */
    fun activate(classId: String): ComPtr = withString(classId) { h ->
        val out = PointerByReference()
        check(combase.RoActivateInstance(h, out), "RoActivateInstance($classId)")
        ComPtr(out.value ?: throw WinRtException(0, "RoActivateInstance($classId) returned null"))
    }

    fun check(hr: Int, what: String) {
        if (hr < 0) throw WinRtException(hr, what)
    }
}

internal class WinRtException(val hr: Int, what: String) : RuntimeException("$what failed: 0x%08X".format(hr))

/** A COM interface pointer; [call] goes through its vtable slot. Released by the owner. */
internal class ComPtr(val pointer: Pointer) {
    fun call(slot: Int, vararg args: Any?): Int {
        val vtable = pointer.getPointer(0)
        val fn = Function.getFunction(vtable.getPointer(slot.toLong() * Native.POINTER_SIZE))
        return fn.invokeInt(arrayOf<Any?>(pointer, *args))
    }

    /** A method whose only argument is an interface pointer out (a property getter): the result, or a throw. */
    fun getObject(slot: Int, what: String): ComPtr {
        val out = PointerByReference()
        WinRt.check(call(slot, out), what)
        return ComPtr(out.value ?: throw WinRtException(0, "$what returned null"))
    }

    fun queryInterface(iid: String): ComPtr? {
        val out = PointerByReference()
        return if (call(0, WinRt.guid(iid), out) >= 0 && out.value != null) ComPtr(out.value) else null
    }

    fun release() {
        runCatching { call(2) }
    }
}
