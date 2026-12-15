package com.avp.tv.data.iptv

import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

data class Programme(val start: Long, val end: Long, val title: String, val description: String)

object XmlTv {
    fun parse(input: InputStream, now: Long): Map<String, List<Programme>> {
        val result = mutableMapOf<String, MutableList<Programme>>()
        val date = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
            isLenient = false
        }
        fun timestamp(raw: String?): Long {
            val stamp = raw?.trim() ?: return 0
            val digits = stamp.takeWhile { it.isDigit() }
            if (digits.length !in listOf(12, 14)) return 0
            val zone = stamp.drop(digits.length).trim().ifBlank { "+0000" }
            return runCatching { date.parse(digits.padEnd(14, '0') + " " + zone)?.time }.getOrNull() ?: 0
        }

        val reader = SAXParserFactory.newInstance().newSAXParser().xmlReader
        reader.setFeature("http://xml.org/sax/features/external-general-entities", false)
        reader.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        reader.entityResolver = org.xml.sax.EntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) }
        reader.contentHandler = object : DefaultHandler() {
            var id = ""
            var start = 0L
            var end = 0L
            var title = ""
            var description = ""
            var field = ""
            var count = 0
            val buffer = StringBuilder()
            override fun startElement(uri: String, local: String, tag: String, attributes: Attributes) {
                if (tag == "programme") {
                    start = timestamp(attributes.getValue("start"))
                    end = timestamp(attributes.getValue("stop"))
                    id = if (end > now && start < now + 24 * 3600000L && start > 0 && end > start)
                        attributes.getValue("channel").orEmpty() else ""
                    title = ""
                    description = ""
                } else if (id.isNotEmpty() && (tag == "title" || tag == "desc")) {
                    field = tag
                    buffer.setLength(0)
                }
            }
            override fun characters(ch: CharArray, offset: Int, length: Int) {
                if (field.isNotEmpty() && buffer.length < 512) buffer.append(ch, offset, minOf(length, 512 - buffer.length))
            }
            override fun endElement(uri: String, local: String, tag: String) {
                if (tag == field) {
                    if (tag == "title" && title.isBlank()) title = buffer.toString().trim()
                    if (tag == "desc" && description.isBlank()) description = buffer.toString().trim()
                    field = ""
                }
                if (tag == "programme" && id.isNotBlank() && title.isNotBlank() && count < 30000) {
                    result.getOrPut(id) { mutableListOf() }.add(Programme(start, end, title, description))
                    count++
                    id = ""
                }
            }
        }
        reader.parse(org.xml.sax.InputSource(input))
        result.values.forEach { it.sortBy { p -> p.start } }
        return result
    }
}
