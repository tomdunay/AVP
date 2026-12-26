package com.avp.tv.ui.modern

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.avp.tv.data.network.IndexedFile
import com.avp.tv.ui.iptv.SearchCheckState
import com.avp.tv.ui.iptv.SearchSuggestion

/** What the open search found. Outlives the page, so that Back from a video or channel shows the same list. */
internal class SearchResults {
    var files by mutableStateOf(emptyList<IndexedFile>())
    var check by mutableStateOf(SearchCheckState())
        private set

    /** The search whose channels were all looked up and tried; there is nothing left to do for it. */
    var settled by mutableStateOf<String?>(null)
        private set

    var suggestions by mutableStateOf(emptyList<SearchSuggestion>())

    /** The first row on screen and how far it is scrolled off. */
    var scroll = 0 to 0

    /** The search that [check] belongs to. */
    private var term: String? = null

    fun checking(term: String) {
        check = if (term == this.term) check.copy(done = false) else SearchCheckState(done = false)
    }

    /** [last] when every source has been searched. Until then, a list for the same search only grows. */
    fun show(term: String, state: SearchCheckState, last: Boolean) {
        val keep = term == this.term && !(last && state.done) && state.working.size < check.working.size
        this.term = term
        check = if (keep) state.copy(working = check.working) else state
        if (last && state.done) settled = term
    }

    fun clear() {
        files = emptyList()
        suggestions = emptyList()
        check = SearchCheckState()
        settled = null
        term = null
        scroll = 0 to 0
    }
}
