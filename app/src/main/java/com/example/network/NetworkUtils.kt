package com.example.network

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import java.net.Inet4Address
import java.net.NetworkInterface

data class LocalNetworkSummary(
    val primaryIpv4: String?,
    val interfaceName: String?,
    val isLikelyHotspotOrWifi: Boolean,
    val allIpv4Addresses: List<String>
)

object NetworkUtils {

    fun getLocalNetworkSummary(): LocalNetworkSummary {
        val candidates = mutableListOf<Triple<String, String, Int>>() // (ip, iface, score)
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                val name = iface.name.lowercase()
                val score = when {
                    name.startsWith("wlan") -> 100
                    name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") -> 95
                    name.startsWith("eth") -> 80
                    name.startsWith("rndis") || name.startsWith("usb") -> 70
                    name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("tun") -> 10
                    else -> 50
                }
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        val siteBonus = if (addr.isSiteLocalAddress) 20 else 0
                        candidates += Triple(ip, iface.name, score + siteBonus)
                    }
                }
            }
        }
        val sorted = candidates.sortedByDescending { it.third }
        val top = sorted.firstOrNull()
        return LocalNetworkSummary(
            primaryIpv4 = top?.first,
            interfaceName = top?.second,
            isLikelyHotspotOrWifi = (top?.third ?: 0) >= 70,
            allIpv4Addresses = sorted.map { it.first }.distinct()
        )
    }

    fun acquireMulticastLock(context: Context, tag: String): WifiManager.MulticastLock? {
        return runCatching {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wifiManager?.createMulticastLock(tag)?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
    }

    fun safeDeviceLabel(): String {
        val model = (Build.MODEL ?: "Android").replace(Regex("[^a-zA-Z0-9_-]"), "")
        return model.take(14).ifBlank { "Phone" }
    }
}
