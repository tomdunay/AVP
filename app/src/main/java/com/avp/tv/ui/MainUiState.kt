package com.avp.tv.ui

import com.avp.tv.data.iptv.IptvCountryGroup
import com.avp.tv.data.model.FileFormatUtils
import com.avp.tv.data.model.NetworkFileItem
import com.avp.tv.data.model.NetworkServer
import com.avp.tv.data.model.SortOrder
import com.avp.tv.data.model.ViewMode
import kotlinx.coroutines.flow.map

enum class NavSection(val label: String) {
    FAVORITES("Favorites"),
    NETWORK("Network"),
    RECENT("Continue"),
    IPTV("IPTV"),
    SETTINGS("Settings")
}

data class IptvUiState(
    val countries: List<IptvCountryGroup> = emptyList(),
    val selectedCountry: String? = null,
    val isLoading: Boolean = false,
    val isBackgroundUpdating: Boolean = false,
    val lastUpdatedMs: Long = 0L,
    val errorMessage: String? = null,
    val searchQuery: String = "",
    val savedChannelIndexByCountry: Map<String, Int> = emptyMap(),
    val selectedCategoryByCountry: Map<String, String?> = emptyMap(),
    val savedCountryGridIndex: Int = 0,
    val deadChannelUrls: Set<String> = emptySet(),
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

    val activeSelectedCategory: String?
        get() = selectedCountry?.let { selectedCategoryByCountry[it] }
}

data class BrowserStackEntry(
    val label: String,
    val path: String,
    val directUri: String? = null
)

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
    val initialScrollIndex: Int = 0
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

data class PlaybackSession(
    val currentItem: NetworkFileItem,
    val playlist: List<NetworkFileItem>,
    val currentIndex: Int,
    val sidecarSubtitles: List<NetworkFileItem>,
    val startPositionMs: Long,
    val server: NetworkServer?,
    val parentPath: String,
    val isIptv: Boolean = false,
    val previousChannelItem: NetworkFileItem? = null
)
