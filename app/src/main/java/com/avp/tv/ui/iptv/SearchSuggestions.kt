package com.avp.tv.ui.iptv

/** One way to finish what is being typed. */
internal data class SearchSuggestion(val text: String, val recent: Boolean = false)

internal const val MOST_SUGGESTIONS = 6
internal const val MOST_RECENT = 100

/** Says nothing about what is on a channel. */
private val QUALITY = setOf("hd", "sd", "fhd", "uhd", "4k", "8k", "hevc")

/** Counts the ways names go on after what was typed. */
internal class Completions(private val term: String) {
    private class Count(var times: Int = 0, val spellings: HashMap<String, Int> = HashMap())
    private val counts = HashMap<String, Count>()

    /** [folded] is [name] after [foldText]. */
    fun add(name: String, folded: String) {
        val at = wordStart(folded, term)
        if (at < 0) return
        // What follows a bracket is the picture size or a remark.
        val limit = folded.indexOfAny(charArrayOf('(', '[', '|'), at).let { if (it < 0) folded.length else it }
        val typed = at + term.length
        if (typed > limit) return
        fun wordEnd(from: Int): Int { var i = from; while (i < limit && folded[i].isLetterOrDigit()) i++; return i }
        var end = wordEnd(typed)
        if (end == typed) {
            var next = typed
            while (next < limit && !folded[next].isLetterOrDigit()) next++
            end = wordEnd(next)
            if (end == next || folded.substring(next, end) in QUALITY) return
        }
        val key = folded.substring(at, end)
        val count = counts.getOrPut(key) { Count() }
        count.times++
        val spelling = if (name.length == folded.length) name.substring(at, end) else key
        count.spellings.merge(spelling, 1, Int::plus)
    }

    /** The most common first. */
    fun best(): List<String> = counts.entries.sortedWith(compareByDescending<Map.Entry<String, Count>> { it.value.times }.thenBy { it.key })
        .take(MOST_SUGGESTIONS).map { entry ->
            entry.value.spellings.entries.maxWith(compareBy({ it.value }, { it.key.first().isUpperCase() })).key
        }
}

/** Where [term] begins a word in [text], or -1. */
internal fun wordStart(text: String, term: String): Int {
    var at = text.indexOf(term)
    while (at > 0 && text[at - 1].isLetterOrDigit()) at = text.indexOf(term, at + 1)
    return at
}

/** Earlier searches first, then countries and kinds, the user's own videos, and channel names. */
internal fun suggestions(term: String, recent: List<String>, groups: List<String>, titles: List<String>, names: List<String>): List<SearchSuggestion> {
    if (term.isEmpty()) return recent.take(MOST_SUGGESTIONS).map { SearchSuggestion(it, recent = true) }
    return (recent.filter { foldText(it).startsWith(term) }.take(2).map { SearchSuggestion(it, recent = true) } +
        (groups.take(2) + titles.take(2) + names).map { SearchSuggestion(it) })
        .distinctBy { foldText(it.text) }.filter { foldText(it.text) != term }.take(MOST_SUGGESTIONS)
}

/** The newest first; a half-typed version of the same search is replaced. */
internal fun addRecentSearch(recent: List<String>, query: String): List<String> {
    val text = query.trim().replace('\n', ' ')
    val term = foldText(text)
    if (term.length < 2) return recent
    return (listOf(text) + recent.filterNot { term.startsWith(foldText(it)) }).take(MOST_RECENT)
}
