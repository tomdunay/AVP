package com.avp.tv.ui.browser

import com.avp.tv.data.model.NetworkFileItem

data class Episode(val series: String, val season: Int, val number: Int, val last: Int) {
    val group get() = series + " S" + season.toString().padStart(2, '0')
    val label get() = group + " E" + number.toString().padStart(2, '0') +
        if (last > number) "-E" + last.toString().padStart(2, '0') else ""
}

object Episodes {
    private val pattern = Regex("""(?i)(?:^|[ ._-])(?:S([0-9]{1,2})[ ._-]*E|([0-9]{1,2})x)([0-9]{1,3})(?:-?E([0-9]{1,3}))?(?![0-9])""")
    private val episodeOnly = Regex("""(?i)^episode[ ._-]+([0-9]{1,3})(?![0-9])""")
    private val seasonFolder = Regex("""(?i)^season[ ._-]+([0-9]{1,2})$""")

    fun parse(name: String, path: String): Episode? {
        val folders = path.trim('/').split('/')
        val match = pattern.find(name)
        if (match == null) {
            val season = seasonFolder.matchEntire(folders.last())?.groupValues?.get(1)?.toInt() ?: return null
            val number = episodeOnly.find(name)?.groupValues?.get(1)?.toInt() ?: return null
            return Episode(folders.dropLast(1).lastOrNull().orEmpty(), season, number, number)
        }
        val parts = match.groupValues
        val series = name.take(match.range.first).replace('.', ' ').replace('_', ' ').trim(' ', '-')
        val number = parts[3].toInt()
        return Episode(series.ifBlank { folders.last() }, (parts[1] + parts[2]).toInt(), number,
            parts[4].toIntOrNull() ?: number)
    }

    fun seasons(items: List<NetworkFileItem>, path: String) = items.asSequence().filter { it.isVideo }
        .mapNotNull { file -> parse(file.name, path)?.let { it to file } }
        .groupBy { it.first.group }.toSortedMap().mapValues { (_, files) ->
            files.sortedBy { it.first.number }.map { it.second }
        }
}
