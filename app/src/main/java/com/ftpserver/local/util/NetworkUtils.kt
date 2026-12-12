package com.ftpserver.local.util

import com.ftpserver.local.data.NetworkAddress
import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkUtils {

    fun localAddresses(): List<NetworkAddress> {
        val result = ArrayList<NetworkAddress>()
        val interfaces = try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        } catch (e: Exception) {
            emptyList()
        }
        for (nif in interfaces) {
            val up = try {
                nif.isUp && !nif.isLoopback
            } catch (e: Exception) {
                false
            }
            if (!up) continue
            for (address in nif.inetAddresses.toList()) {
                if (address !is Inet4Address) continue
                if (address.isLoopbackAddress || address.isLinkLocalAddress) continue
                val host = address.hostAddress ?: continue
                if (!isPrivate(host)) continue
                result.add(NetworkAddress(label(nif.name), host))
            }
        }
        return result.distinctBy { it.address }.sortedBy { it.name }
    }

    private fun isPrivate(host: String): Boolean {
        val parts = host.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4) return false
        return when {
            parts[0] == 10 -> true
            parts[0] == 192 && parts[1] == 168 -> true
            parts[0] == 172 && parts[1] in 16..31 -> true
            parts[0] == 100 && parts[1] in 64..127 -> true
            else -> false
        }
    }

    private fun label(interfaceName: String): String = when {
        interfaceName.startsWith("wlan") -> "Wi-Fi"
        interfaceName.startsWith("ap") || interfaceName.startsWith("swlan") -> "热点"
        interfaceName.startsWith("eth") -> "有线"
        interfaceName.startsWith("rndis") || interfaceName.startsWith("usb") -> "USB 共享"
        interfaceName.startsWith("tun") || interfaceName.startsWith("ppp") -> "VPN"
        interfaceName.startsWith("clat") -> "移动网络"
        else -> interfaceName
    }
}
