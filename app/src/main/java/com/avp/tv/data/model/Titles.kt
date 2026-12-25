package com.avp.tv.data.model

import com.avp.tv.ui.browser.Episodes

private val RELEASE_TAG = Regex(
    """(?i)(?<=[\s\[(._-])(2160p|1440p|1080[pi]|720p|576p|480p|4k|uhd|hdr10\+?|hdr|dovi|blu-?ray|b[rd]rip|web-?dl|web-?rip|dvd-?rip|hdtv|remux|x26[45]|h[ .]?26[45]|hevc|10bit|aac|dts(-hd)?|truehd|atmos|repack)(?=[\s\])._-]|$)"""
)
private val EDGES = charArrayOf(' ', '-', '.', '_', '[', '(', '+')

/** A file name as a person would write the title: no extension, dots or release tags. Other names stay as they are. */
fun cleanTitle(fileName: String): String {
    if (!FileFormatUtils.isVideoFile(fileName)) return fileName
    val base = FileFormatUtils.baseNameOf(fileName)
    val tag = RELEASE_TAG.find(base)?.range?.first ?: base.length
    var title = base.substring(0, tag).trimEnd(*EDGES).ifBlank { base }
    if (' ' !in title) title = title.replace('.', ' ').replace('_', ' ')
    title = title.trim()
    val episode = Episodes.parse(title, "") ?: return title
    if (episode.series.isBlank()) return title
    val last = if (episode.last > episode.number) "–${episode.last}" else ""
    val name = Regex("""(?i)(S\d{1,2}[ ._-]*E\d{1,3}|\d{1,2}x\d{1,3})(-?E?\d{1,3})?""").find(title)
        ?.let { title.substring(it.range.last + 1).trim(*EDGES) }.orEmpty()
    return "${episode.series} · S${episode.season} E${episode.number}$last" + if (name.isBlank()) "" else " · $name"
}
