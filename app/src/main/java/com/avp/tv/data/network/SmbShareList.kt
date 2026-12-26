package com.avp.tv.data.network

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ImpersonationLevel
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.PipeShare
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumSet

/**
 * Asks a server which folders it shares: NetrShareEnum over the "srvsvc" pipe, which SMBJ itself does not offer.
 */
internal object SmbShareList {
    private const val RESPONSE = 2
    private const val BIND_ACK = 12
    private const val LAST_FRAGMENT = 0x02
    private const val HEADER = 24
    private const val MAX_FRAGMENT = 4280
    private const val MAX_SHARES = 10_000

    /** Names of the shared folders, without printers, pipes and hidden shares such as "C$". */
    fun read(session: Session, host: String): List<String> = (session.connectShare("IPC$") as PipeShare).use { ipc ->
        ipc.open(
            "srvsvc", SMB2ImpersonationLevel.Impersonation,
            EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE), null,
            EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE),
            SMB2CreateDisposition.FILE_OPEN, null
        ).use { pipe ->
            val ack = pipe.transact(bindRequest())
            if (ack.size < 3 || ack[2].toInt() != BIND_ACK) throw IOException("The server does not list its folders")
            val body = java.io.ByteArrayOutputStream()
            var packet = pipe.transact(shareRequest(host))
            while (true) {
                if (packet.size < HEADER || packet[2].toInt() != RESPONSE) throw IOException("The server does not list its folders")
                val length = (ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN).getShort(8).toInt() and 0xFFFF)
                // A fragment can arrive in several reads.
                while (packet.size < length) packet += more(pipe::read)
                body.write(packet, HEADER, length - HEADER)
                if (packet[3].toInt() and LAST_FRAGMENT != 0) break
                packet = packet.copyOfRange(length, packet.size)
                while (packet.size < HEADER) packet += more(pipe::read)
            }
            parse(body.toByteArray())
        }
    }

    private fun more(read: (ByteArray) -> Int): ByteArray {
        val buffer = ByteArray(MAX_FRAGMENT)
        val count = read(buffer)
        if (count <= 0) throw IOException("The list of folders was cut off")
        return buffer.copyOf(count)
    }

    private fun packet(type: Int, body: ByteArray): ByteArray = ByteBuffer.allocate(16 + body.size).order(ByteOrder.LITTLE_ENDIAN)
        .put(5).put(0).put(type.toByte()).put(3).putInt(0x10).putShort((16 + body.size).toShort()).putShort(0).putInt(1)
        .put(body).array()

    private fun bindRequest(): ByteArray = packet(11, ByteBuffer.allocate(56).order(ByteOrder.LITTLE_ENDIAN)
        .putShort(MAX_FRAGMENT.toShort()).putShort(MAX_FRAGMENT.toShort()).putInt(0)
        .putInt(1).putShort(0).putShort(1)
        // srvsvc 3.0, then the plain NDR encoding 2.0
        .putInt(0x4b324fc8).putShort(0x1670).putShort(0x01d3).put(bytes(0x12, 0x78, 0x5a, 0x47, 0xbf, 0x6e, 0xe1, 0x88)).putInt(3)
        .putInt(0x8a885d04.toInt()).putShort(0x1ceb).putShort(0x11c9).put(bytes(0x9f, 0xe8, 0x08, 0x00, 0x2b, 0x10, 0x48, 0x60)).putInt(2)
        .array())

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun shareRequest(host: String): ByteArray {
        val name = "\\\\$host\u0000"
        val text = name.toByteArray(Charsets.UTF_16LE)
        val padded = (text.size + 3) / 4 * 4
        val stub = ByteBuffer.allocate(16 + padded + 28).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x20000).putInt(name.length).putInt(0).putInt(name.length).put(text)
        stub.position(16 + padded)
        // Level 1 (name, type, comment), an empty list to fill, no size limit, start at the beginning.
        stub.putInt(1).putInt(1).putInt(0x20004).putInt(0).putInt(0).putInt(-1).putInt(0)
        val body = ByteBuffer.allocate(8 + stub.capacity()).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(stub.capacity()).putShort(0).putShort(15).put(stub.array())
        return packet(0, body.array())
    }

    internal fun parse(reply: ByteArray): List<String> {
        val data = ByteBuffer.wrap(reply).order(ByteOrder.LITTLE_ENDIAN)
        val status = data.getInt(reply.size - 4)
        if (status != 0) throw IOException("The server does not list its folders ($status)")
        data.position(8)
        if (data.getInt() == 0) return emptyList()
        val count = data.getInt()
        if (data.getInt() == 0 || count == 0) return emptyList()
        if (count !in 1..MAX_SHARES) throw IOException("The list of folders is damaged")
        data.getInt()
        val rows = List(count) { Triple(data.getInt() != 0, data.getInt(), data.getInt() != 0) }
        fun text(): String {
            data.getInt(); data.getInt()
            val length = data.getInt()
            if (length < 0 || length > data.remaining() / 2) throw IOException("The list of folders is damaged")
            val value = ByteArray(length * 2).also { data.get(it) }
            data.position(minOf(data.limit(), (data.position() + 3) / 4 * 4))
            return String(value, Charsets.UTF_16LE).trimEnd('\u0000')
        }
        return rows.mapNotNull { (named, type, commented) ->
            val name = if (named) text() else ""
            if (commented) text()
            // Type 0 is a folder; the highest bit marks the system's own shares.
            name.takeIf { type == 0 && it.isNotBlank() && !it.endsWith("$") }
        }
    }
}
