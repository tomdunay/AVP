package com.avp.tv.data.network

import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private const val NB_TAG = "AVP_NETBIOS"

/**
 * Lightweight NetBIOS Name Service (UDP port 137) resolver.
 * Resolves LAN NetBIOS hostnames like "READYSHARE" to their IPv4 address (e.g. 192.168.1.1)
 * so SMBJ can connect directly for fast browsing and file/folder deletion.
 */
object NetBiosResolver {

    private val ipCache = ConcurrentHashMap<String, String>()
    private val ipv4Regex = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

    fun resolveHost(host: String): String {
        val clean = host.trim().removePrefix("smb://").trimEnd('/')
        if (clean.isBlank() || ipv4Regex.matches(clean)) return clean

        val key = clean.uppercase(Locale.US)
        ipCache[key]?.let { return it }

        // 1. Try standard DNS first
        runCatching {
            val addr = InetAddress.getByName(clean)
            val ip = addr.hostAddress
            if (!ip.isNullOrBlank()) {
                ipCache[key] = ip
                return ip
            }
        }

        // 2. Send NetBIOS broadcast Name Query on UDP 137
        val resolved = queryNetBios(key)
        if (resolved != null) {
            Log.d(NB_TAG, "Resolved NetBIOS '$clean' -> $resolved")
            ipCache[key] = resolved
            return resolved
        }

        return clean
    }

    private fun queryNetBios(netBiosName: String): String? {
        return runCatching {
            val query = buildNameQueryPacket(netBiosName)
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 1500
                val broadcastAddr = InetAddress.getByName("255.255.255.255")
                socket.send(DatagramPacket(query, query.size, broadcastAddr, 137))

                val buf = ByteArray(512)
                val resp = DatagramPacket(buf, buf.size)
                socket.receive(resp)
                parseIpFromResponse(buf, resp.length) ?: resp.address?.hostAddress
            }
        }.onFailure {
            Log.d(NB_TAG, "NetBIOS query for '$netBiosName' did not resolve: ${it.message}")
        }.getOrNull()
    }

    private fun buildNameQueryPacket(name: String): ByteArray {
        val padded = name.take(15).padEnd(15, ' ') + '\u0020' // 0x20 = File Server service
        val encoded = ByteArray(32)
        for (i in 0 until 16) {
            val b = padded[i].code and 0xFF
            encoded[i * 2] = ('A'.code + ((b shr 4) and 0x0F)).toByte()
            encoded[i * 2 + 1] = ('A'.code + (b and 0x0F)).toByte()
        }

        val packet = ByteArray(50)
        // Transaction ID
        packet[0] = 0x13
        packet[1] = 0x37
        // Flags: Broadcast Name Query (0x0110)
        packet[2] = 0x01
        packet[3] = 0x10
        // Questions = 1
        packet[5] = 0x01
        // Question Name length = 32
        packet[12] = 0x20
        System.arraycopy(encoded, 0, packet, 13, 32)
        // Null terminator at 45
        packet[45] = 0x00
        // Type NB (0x0020)
        packet[46] = 0x00
        packet[47] = 0x20
        // Class IN (0x0001)
        packet[48] = 0x00
        packet[49] = 0x01
        return packet
    }

    private fun parseIpFromResponse(buf: ByteArray, length: Int): String? {
        // Positive Name Query Response ends with [NB_FLAGS(2 bytes)][IP(4 bytes)]
        if (length < 62) return null
        val ipOffset = length - 4
        val b0 = buf[ipOffset].toInt() and 0xFF
        val b1 = buf[ipOffset + 1].toInt() and 0xFF
        val b2 = buf[ipOffset + 2].toInt() and 0xFF
        val b3 = buf[ipOffset + 3].toInt() and 0xFF
        if (b0 == 0 && b1 == 0 && b2 == 0 && b3 == 0) return null
        return "$b0.$b1.$b2.$b3"
    }
}
