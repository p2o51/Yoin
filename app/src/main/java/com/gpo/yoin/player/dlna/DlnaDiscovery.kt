package com.gpo.yoin.player.dlna

import android.content.Context
import android.net.wifi.WifiManager
import com.gpo.yoin.shared.dlna.DlnaSsdp

internal class DlnaDiscovery(context: Context, private val client: DlnaClient) {
    private val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    suspend fun discover(): List<DlnaDevice> = DlnaSsdp.describeAll(search(), client::describe)

    private suspend fun search() = run {
        val lock = wifi?.createMulticastLock("YoinDlnaDiscovery")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        try {
            DlnaSsdp.search()
        } finally {
            if (lock?.isHeld == true) lock.release()
        }
    }
}
