package com.avp.tv.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.avp.tv.R
import com.avp.tv.data.iptv.IptvCountryGroup
import com.avp.tv.data.iptv.IptvSource
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.model.SortOrder
import com.avp.tv.data.model.ViewMode
import com.avp.tv.i18n.str
import kotlinx.coroutines.flow.map

enum class NavSection(@param:StringRes val labelRes: Int) {
    HOME(R.string.nav_home),
    FAVORITES(R.string.nav_favorites),
    NETWORK(R.string.nav_network),
    RECENT(R.string.nav_recent),
    IPTV(R.string.nav_iptv),
    SETTINGS(R.string.nav_settings);

    val label: String get() = str(labelRes)

    fun visibleInRail(hidden: Set<String>) = this == SETTINGS || name !in hidden

    fun visibleOrFallback(hidden: Set<String>): NavSection =
        if (visibleInRail(hidden)) this else entries.first { it.visibleInRail(hidden) }
}

@Immutable
data class IptvUiState(
    /** Which IPTV menu entry is showing: the country lists, or one FAST service. */
    val source: IptvSource = IptvSource.COUNTRIES,
    val countries: List<IptvCountryGroup> = emptyList(),
    val selectedCountry: String? = null,
    val isLoading: Boolean = false,
    val isBackgroundUpdating: Boolean = false,
    val lastUpdatedMs: Long = 0L,
    val errorMessage: String? = null,
    val searchQuery: String = "",
    val savedChannelIndexByCountry: Map<String, Int> = emptyMap(),
    /** The channel itself: pinning one, or finding one offline, changes positions in the list. */
    val savedChannelUrlByCountry: Map<String, String> = emptyMap(),
    val selectedCategoryByCountry: Map<String, String?> = emptyMap(),
    val savedCountryGridIndex: Int = 0,
    val deadChannelUrls: Set<String> = emptySet(),
    val aliveChannelUrls: Set<String> = emptySet(),
    val showHiddenChannels: Boolean = false,
    val isCheckingStreams: Boolean = false,
    val streamCheckCheckedCount: Int = 0,
    val streamCheckTotalCount: Int = 0
) {
    val totalChannels: Int
        get() = countries.sumOf { it.channels.size }

    val activeCountryGroup: IptvCountryGroup?
        get() = selectedCountry?.let { name -> countries.firstOrNull { it.country == name } }

    val activeSavedChannelIndex: Int
        get() = selectedCountry?.let { savedChannelIndexByCountry[it] } ?: 0

    val activeSavedChannelUrl: String?
        get() = selectedCountry?.let { savedChannelUrlByCountry[it] }

    val activeSelectedCategory: String?
        get() = selectedCountry?.let { selectedCategoryByCountry[it] }
}

@Immutable
data class BrowserStackEntry(
    val label: String,
    val path: String,
    val directUri: String? = null
)

@Immutable
data class BrowserUiState(
    val server: NetworkServer? = null,
    val currentPath: String = "",
    val currentDirectUri: String? = null,
    val navStack: List<BrowserStackEntry> = emptyList(),
    val rawItems: List<NetworkFileItem> = emptyList(),
    val visibleItems: List<NetworkFileItem> = emptyList(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val sortOrder: SortOrder = SortOrder.NAME_ASC,
    val viewMode: ViewMode = ViewMode.LIST,
    val searchQuery: String = "",
    val initialScrollIndex: Int = 0,
    val initialFocusUri: String? = null
) {
    val breadcrumbs: List<String>
        get() {
            if (navStack.isNotEmpty()) return navStack.map { it.label }
            val srv = server ?: return emptyList()
            val list = mutableListOf(srv.name)
            if (currentPath.isNotBlank()) {
                list.addAll(currentPath.split('/').filter { it.isNotBlank() })
            }
            return list
        }

    val currentFolderUri: String
        get() = currentDirectUri?.takeIf { it.isNotBlank() }
            ?: server?.let { FileFormatUtils.buildVlcUri(it, currentPath) }
            ?: ""
}

@Immutable
data class PlaybackSession(
    val currentItem: NetworkFileItem,
    val playlist: List<NetworkFileItem>,
    val currentIndex: Int,
    val sidecarSubtitles: List<NetworkFileItem>,
    val startPositionMs: Long,
    val server: NetworkServer?,
    val parentPath: String,
    val parentDirectUri: String? = null,
    val isIptv: Boolean = false,
    val previousChannelItem: NetworkFileItem? = null,
    val channelListName: String? = null
)

/** A directly opened channel can be outside the active list (index -1). */
internal fun channelStep(current: Int, delta: Int, size: Int): Int = when {
    size == 0 -> -1
    current < 0 -> if (delta > 0) 0 else size - 1
    else -> Math.floorMod(current + delta, size)
}
