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

    private data class CachedIp(val ip: String, val cachedAtMs: Long)

    private const val CACHE_TTL_MS = 5L * 60L * 1000L
    private val ipCache = ConcurrentHashMap<String, CachedIp>()
    private val ipv4Regex = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

    fun invalidate(host: String) {
        val clean = host.trim().removePrefix("smb://").trimEnd('/')
        if (clean.isNotBlank()) {
            ipCache.remove(clean.uppercase(Locale.US))
        }
    }

    fun resolveHost(host: String): String {
        val clean = host.trim().removePrefix("smb://").trimEnd('/')
        if (clean.isBlank() || ipv4Regex.matches(clean)) return clean

        val key = clean.uppercase(Locale.US)
        val now = System.currentTimeMillis()
        ipCache[key]?.let { cached ->
            if (now - cached.cachedAtMs < CACHE_TTL_MS) {
                return cached.ip
            } else {
                ipCache.remove(key, cached)
            }
        }

        // 1. Try standard DNS first
        runCatching {
            val addr = InetAddress.getByName(clean)
            val ip = addr.hostAddress
            if (!ip.isNullOrBlank()) {
                ipCache[key] = CachedIp(ip, now)
                return ip
            }
        }

        // 2. Send NetBIOS broadcast Name Query on UDP 137
        val resolved = queryNetBios(key)
        if (resolved != null) {
            Log.d(NB_TAG, "Resolved NetBIOS '$clean' -> $resolved")
            ipCache[key] = CachedIp(resolved, now)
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
                parseIpFromResponse(buf, resp.length, resp.address?.hostAddress)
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

    private fun parseIpFromResponse(buf: ByteArray, length: Int, senderIp: String?): String? {
        // RFC 1002 Positive Name Query Response: 12-byte header + 34-byte name + 10-byte RR header + N*6-byte RDATA
        if (length < 62) return null
        // Validate Transaction ID (0x1337), Response bit (0x80), RCODE == 0, ANCOUNT >= 1
        if (buf[0] != 0x13.toByte() || buf[1] != 0x37.toByte()) return null
        val isResponse = (buf[2].toInt() and 0x80) != 0
        val rcode = buf[3].toInt() and 0x0F
        val anCount = ((buf[6].toInt() and 0xFF) shl 8) or (buf[7].toInt() and 0xFF)
        if (!isResponse || rcode != 0 || anCount < 1) return null

        // Standard NB answer RDATA starts at offset 56: repeated [NB_FLAGS(2)][IP(4)]
        val rdataLen = ((buf[54].toInt() and 0xFF) shl 8) or (buf[55].toInt() and 0xFF)
        val end = minOf(length, 56 + rdataLen)
        var firstValid: String? = null
        var offset = 56
        while (offset + 6 <= end) {
            val b0 = buf[offset + 2].toInt() and 0xFF
            val b1 = buf[offset + 3].toInt() and 0xFF
            val b2 = buf[offset + 4].toInt() and 0xFF
            val b3 = buf[offset + 5].toInt() and 0xFF
            if (b0 != 0 || b1 != 0 || b2 != 0 || b3 != 0) {
                val candidate = "$b0.$b1.$b2.$b3"
                if (candidate == senderIp) return candidate
                if (firstValid == null) firstValid = candidate
            }
            offset += 6
        }
        return firstValid
    }
}
