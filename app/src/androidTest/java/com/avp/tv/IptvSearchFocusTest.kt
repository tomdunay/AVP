package com.avp.tv

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.avp.tv.data.iptv.IptvChannel
import com.avp.tv.data.iptv.IptvCountryGroup
import com.avp.tv.ui.IptvUiState
import com.avp.tv.ui.iptv.ChannelDirectory
import com.avp.tv.ui.iptv.IptvScreen
import com.avp.tv.ui.theme.AvpTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class IptvSearchFocusTest {
    @get:Rule val compose = createComposeRule()
    private val field get() = compose.onNode(hasSetTextAction())
    private val first get() = compose.onNodeWithText("News One")
    private val query = mutableStateOf("news")
    private val ready = CompletableDeferred<Unit>()

    private fun openSearch(delayed: Boolean = false) {
        val directory = ChannelDirectory(ApplicationProvider.getApplicationContext())
        val group = IptvCountryGroup("US", listOf("One", "Two").map {
            IptvChannel(it, "News $it", "https://example.invalid/$it", "US")
        })
        val groups = listOf(group)
        if (!delayed) ready.complete(Unit)
        compose.setContent {
            AvpTheme {
                IptvScreen(
                    state = IptvUiState(countries = if (delayed) emptyList() else groups, searchQuery = query.value),
                    favoriteUris = emptySet(), pinnedCountries = emptySet(), pinnedChannels = emptySet(),
                    hiddenChannels = emptySet(), channelGridView = false,
                    onToggleChannelGridView = {}, onSelectCountry = { _, _ -> },
                    onPlayChannel = { _, _, _ -> error("Focus must not start playback") },
                    onToggleFavoriteChannel = {}, onToggleFavoriteCountry = {},
                    onTogglePinCountryToTop = {}, onTogglePinChannelToTop = {}, onToggleHideChannel = {},
                    onToggleShowHiddenChannels = {}, onUnhideAllChannels = {}, onCheckCountryStreams = {},
                    onHideOfflineChannels = {}, onSelectCategory = {}, directory = directory,
                    loadSearchSource = { ready.await(); Result.success(groups) },
                    onUpdateSearch = { query.value = it }, onRefresh = {}, onAddCustomM3uUrl = {}
                )
            }
        }
        if (!delayed) compose.waitUntilExactlyOneExists(hasText("News One"), 10000)
        field.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
    }

    private fun verifyFirst() {
        compose.waitUntilExactlyOneExists(hasText("News One") and isFocused(), 10000)
        first.assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("News Two").assertIsFocused()
        field.assertTextContains("news")
    }

    @Test fun backSelectsFirstMatch() {
        openSearch()
        field.performKeyInput { pressKey(Key.Back) }
        verifyFirst()
    }

    @Test fun androidBackDismissesKeyboardAndSelectsFirstMatch() {
        openSearch()
        field.performClick()
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        // Let the system keyboard finish its entrance animation before sending
        // the same Android Back event a remote sends through the input dispatcher.
        android.os.SystemClock.sleep(1200)
        instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        verifyFirst()
    }

    @Test fun downSelectsFirstMatch() {
        openSearch()
        field.performKeyInput { pressKey(Key.DirectionDown) }
        verifyFirst()
    }

    @Test fun searchActionWaitsForResults() {
        openSearch(delayed = true)
        field.performImeAction()
        ready.complete(Unit)
        verifyFirst()
    }
}
