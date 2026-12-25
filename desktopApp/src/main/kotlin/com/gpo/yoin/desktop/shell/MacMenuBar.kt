package com.gpo.yoin.desktop.shell

import androidx.compose.runtime.snapshotFlow
import com.gpo.yoin.desktop.app.MacMenus
import com.gpo.yoin.desktop.app.MenuCommand
import com.gpo.yoin.desktop.app.MenuEntry
import com.gpo.yoin.desktop.app.MenuGroup
import com.gpo.yoin.desktop.app.MenuSeparator
import com.gpo.yoin.desktop.app.TopMenu
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.mb_next
import com.gpo.yoin.desktop.res.mb_pause
import com.gpo.yoin.desktop.res.mb_play
import com.gpo.yoin.desktop.res.mb_previous
import java.awt.EventQueue
import java.awt.event.KeyEvent
import javax.swing.JCheckBoxMenuItem
import javax.swing.JMenu
import javax.swing.JMenuBar
import javax.swing.JMenuItem
import javax.swing.KeyStroke
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/**
 * The macOS menu bar, drawn by macOS itself (`apple.laf.useScreenMenuBar`): Swing menus built from [MacMenus]. Each Yoin
 * window gets its own [create]d bar and one more is the default bar macOS shows while no window is open (the main one
 * closed while music plays), so Playback and Window › Yoin still work then. [watch] keeps labels, checks and enabled
 * states in step with the app.
 *
 * Keys: while a Yoin window is key, every key goes to Java first and [handleShortcut] takes the menus' key equivalents
 * (MacMenusTest checks each one), so an item reached through its key equivalent does nothing here — only a click (or
 * a key with no window open) runs it. Each run reads the command afresh from [MacMenus.build], never a stale one.
 */
class MacMenuBar(private val app: YoinApp) {
    private class Bar(val root: JMenuBar, val items: Map<String, JMenuItem>, val menus: Map<String, JMenu>)

    private val bars = mutableListOf<Bar>()
    private val strings = HashMap<StringResource, String>()
    private var dock: java.awt.PopupMenu? = null
    private val dockItems = HashMap<String, java.awt.MenuItem>()

    private fun text(r: StringResource): String = strings.getOrPut(r) { runBlocking { getString(r) } }

    /** A new bar for one window (Swing parents a bar to one frame). */
    fun create(): JMenuBar {
        val menus = MacMenus.build(app)
        val items = HashMap<String, JMenuItem>()
        val jmenus = HashMap<String, JMenu>()
        val bar = JMenuBar()
        fun fill(target: JMenu, entries: List<MenuEntry>) {
            entries.forEach { e ->
                when (e) {
                    is MenuSeparator -> target.addSeparator()
                    is MenuGroup -> {
                        val sub = JMenu(text(e.label))
                        jmenus[e.id] = sub
                        fill(sub, e.entries)
                        target.add(sub)
                    }
                    is MenuCommand -> {
                        val item = if (e.checked != null) JCheckBoxMenuItem(text(e.label), e.checked) else JMenuItem(text(e.label))
                        e.key?.let { k ->
                            var mods = 0
                            if (k.cmd) mods = mods or com.gpo.yoin.desktop.DesktopOs.shortcutMask
                            if (k.shift) mods = mods or KeyEvent.SHIFT_DOWN_MASK
                            if (k.alt) mods = mods or KeyEvent.ALT_DOWN_MASK
                            item.accelerator = KeyStroke.getKeyStroke(k.keyCode, mods)
                        }
                        item.isEnabled = e.enabled
                        item.addActionListener { run(e.id) }
                        items[e.id] = item
                        target.add(item)
                    }
                }
            }
        }
        menus.forEach { top ->
            val m = JMenu(text(top.title))
            jmenus[top.id] = m
            fill(m, top.entries)
            bar.add(m)
        }
        bars += Bar(bar, items, jmenus)
        return bar
    }

    /** Forgets a bar whose window went away. */
    fun release(bar: JMenuBar) {
        bars.removeAll { it.root === bar }
    }

    /** Runs the command [id] as it is now; a key equivalent's own event is [handleShortcut]'s, not ours. */
    private fun run(id: String) {
        if (EventQueue.getCurrentEvent() is KeyEvent) return
        MacMenus.commands(MacMenus.build(app)).firstOrNull { it.id == id && it.enabled }?.action?.invoke()
    }

    /** The Dock icon's menu: Play / Pause, Next, Previous. */
    fun createDockMenu(): java.awt.PopupMenu {
        val p = java.awt.PopupMenu()
        listOf("playback.playPause" to Res.string.mb_play, "playback.next" to Res.string.mb_next, "playback.previous" to Res.string.mb_previous).forEach { (id, r) ->
            val item = java.awt.MenuItem(text(r))
            item.addActionListener { MacMenus.commands(MacMenus.build(app)).firstOrNull { it.id == id && it.enabled }?.action?.invoke() }
            dockItems[id] = item
            p.add(item)
        }
        dock = p
        refresh()
        return p
    }

    /** Brings every bar (and the Dock menu) in line with the app now. Swing thread. */
    fun refresh() {
        val menus = MacMenus.build(app)
        val commands = MacMenus.commands(menus).associateBy { it.id }
        val groups = HashMap<String, StringResource>()
        fun walk(entries: List<MenuEntry>) = entries.forEach { if (it is MenuGroup) groups[it.id] = it.label }
        menus.forEach { walk(it.entries) }
        bars.forEach { bar ->
            bar.items.forEach { (id, item) ->
                val c = commands[id] ?: return@forEach
                val t = text(c.label)
                if (item.text != t) item.text = t
                if (item.isEnabled != c.enabled) item.isEnabled = c.enabled
                if (item is JCheckBoxMenuItem && c.checked != null && item.state != c.checked) item.state = c.checked
            }
            groups.forEach { (id, label) -> bar.menus[id]?.let { if (it.text != text(label)) it.text = text(label) } }
        }
        dockItems.forEach { (id, item) ->
            val c = commands[id] ?: return@forEach
            val t = if (id == "playback.playPause") text(if (app.playback.value.isPlaying) Res.string.mb_pause else Res.string.mb_play) else text(c.label)
            if (item.label != t) item.label = t
            item.isEnabled = c.enabled
        }
    }

    /** What the bars show, without the actions: refreshes only when it changes. */
    private fun signature(menus: List<TopMenu>) = MacMenus.commands(menus).map { listOf(it.id, it.label.key, it.enabled, it.checked) }

    /** Keeps the bars in step with the app (call from the Swing thread's scope; runs until cancelled). */
    suspend fun watch() {
        merge(
            app.playback.map { Unit },
            app.marks.hearts.map { Unit },
            app.store.data.map { app.translatesLyrics }.distinctUntilChanged().map { Unit },
            snapshotFlow { signature(MacMenus.build(app)) }.map { Unit },
        ).conflate().collect { refresh() }
    }
}
