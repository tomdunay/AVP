package com.avp.tv

import com.avp.tv.data.network.SmbShareList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SmbShareListTest {
    private fun reply(shares: List<Pair<String, Int>>, status: Int = 0): ByteArray {
        val data = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
        data.putInt(1).putInt(1).putInt(0x20000).putInt(shares.size).putInt(if (shares.isEmpty()) 0 else 0x20004)
        if (shares.isNotEmpty()) data.putInt(shares.size)
        shares.forEach { (_, type) -> data.putInt(0x20008).putInt(type).putInt(0x2000c) }
        fun text(value: String) {
            val full = value + "\u0000"
            data.putInt(full.length).putInt(0).putInt(full.length).put(full.toByteArray(Charsets.UTF_16LE))
            while (data.position() % 4 != 0) data.put(0)
        }
        shares.forEach { (name, _) -> text(name); text("") }
        data.putInt(shares.size).putInt(0).putInt(status)
        return data.array().copyOf(data.position())
    }

    @Test
    fun listsFoldersOnly() {
        val shares = listOf("Tom’s Public Folder" to 0, "IPC$" to 0x80000003.toInt(), "Printer" to 1, "C$" to 0, "Films" to 0)
        assertEquals(listOf("Tom’s Public Folder", "Films"), SmbShareList.parse(reply(shares)))
        assertEquals(emptyList<String>(), SmbShareList.parse(reply(emptyList())))
    }

    @Test
    fun refusalIsAnError() {
        assertThrows(IOException::class.java) { SmbShareList.parse(reply(emptyList(), status = 5)) }
    }
}
