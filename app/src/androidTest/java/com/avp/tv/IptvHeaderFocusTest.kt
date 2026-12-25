package com.avp.tv

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.avp.tv.data.iptv.IptvChannel
import com.avp.tv.data.iptv.IptvCountryGroup
import com.avp.tv.ui.IptvUiState
import com.avp.tv.ui.iptv.ChannelDirectory
import com.avp.tv.ui.iptv.IptvScreen
import com.avp.tv.ui.theme.AvpTheme
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class IptvHeaderFocusTest {
    @get:Rule val compose = createComposeRule()

    // The buttons sit to the right of the list, so a plain Up would skip them.
    @Test fun upFromChannelsReachesTheButtons() {
        val group = IptvCountryGroup("US", listOf("One", "Two").map {
            IptvChannel(it, "News $it", "https://example.invalid/$it", "US")
        })
        compose.setContent {
            AvpTheme {
                IptvScreen(
                    state = IptvUiState(countries = listOf(group), selectedCountry = "US"),
                    favoriteUris = emptySet(), pinnedCountries = emptySet(), pinnedChannels = emptySet(),
                    hiddenChannels = emptySet(), channelGridView = false,
                    onToggleChannelGridView = {}, onSelectCountry = { _, _ -> },
                    onPlayChannel = { _, _, _ -> error("Focus must not start playback") },
                    onToggleFavoriteChannel = {}, onToggleFavoriteCountry = {},
                    onTogglePinCountryToTop = {}, onTogglePinChannelToTop = {}, onToggleHideChannel = {},
                    onToggleShowHiddenChannels = {}, onUnhideAllChannels = {}, onCheckCountryStreams = {},
                    onHideOfflineChannels = {}, onSelectCategory = {},
                    directory = ChannelDirectory(ApplicationProvider.getApplicationContext()), onRefresh = {}
                )
            }
        }
        compose.waitUntilExactlyOneExists(hasText("News One") and isFocused(), 10000)
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithText("Add to favorites", ignoreCase = true).assertIsFocused()
    }
}
