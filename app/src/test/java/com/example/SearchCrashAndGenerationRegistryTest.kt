package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.data.model.curatedBuiltInSources
import com.example.data.network.GenerationCallRegistry
import com.example.ui.screens.ExplorerScreen
import com.example.ui.theme.HalamanTheme
import com.example.viewmodel.HalamanUiState
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class SearchCrashAndGenerationRegistryTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val client = OkHttpClient()

    private fun dummyCall(path: String) =
        client.newCall(Request.Builder().url("https://example.com/$path").build())

    @Test
    fun generationCallRegistry_detachesOnlyTargetGeneration() {
        val registry = GenerationCallRegistry()
        val callGen1A = dummyCall("g1-a")
        val callGen1B = dummyCall("g1-b")
        val callGen2A = dummyCall("g2-a")

        assertTrue(registry.register(1L, callGen1A))
        assertTrue(registry.register(1L, callGen1B))
        assertTrue(registry.register(2L, callGen2A))
        assertEquals(2, registry.trackedGenerationCount())
        assertEquals(2, registry.trackedCallCount(1L))
        assertEquals(1, registry.trackedCallCount(2L))

        val detached = registry.detachGeneration(1L)
        assertEquals(2, detached.size)
        assertTrue(detached.containsAll(listOf(callGen1A, callGen1B)))
        detached.forEach { it.cancel() }

        assertTrue(callGen1A.isCanceled())
        assertTrue(callGen1B.isCanceled())
        assertFalse(callGen2A.isCanceled())
        assertEquals(1, registry.trackedGenerationCount())
        assertEquals(0, registry.trackedCallCount(1L))
        assertEquals(1, registry.trackedCallCount(2L))

        // Cleanup gen 2
        registry.unregister(2L, callGen2A)
        registry.markGenerationFinished(2L)
        assertEquals(0, registry.trackedGenerationCount())
    }

    @Test
    fun generationCallRegistry_rejectsLateRegistrationOnCancelledGenerationAndCleansUp() {
        val registry = GenerationCallRegistry()
        val earlyCall = dummyCall("early")
        val lateCall = dummyCall("late")

        assertTrue(registry.register(7L, earlyCall))
        val detached = registry.detachGeneration(7L)
        assertEquals(listOf(earlyCall), detached)

        // Late registration for cancelled generation 7 must be rejected
        assertFalse(registry.register(7L, lateCall))
        assertEquals(0, registry.trackedCallCount(7L))

        // Once generation 7 is marked finished, marker is cleared
        registry.markGenerationFinished(7L)
        assertEquals(0, registry.trackedGenerationCount())
        assertTrue(registry.register(8L, lateCall))
        registry.unregister(8L, lateCall)
        assertEquals(0, registry.trackedGenerationCount())
    }

    @Test
    fun explorerScreen_focusSearchAndToggleImeInsets_doesNotCrashAndKeepsFabOverlay() {
        val latestQuery = androidx.compose.runtime.mutableStateOf("")
        var capturedHostView: android.view.View? = null
        var triggeredQuery = ""
        val initialState = HalamanUiState(
            library = emptyList(),
            sources = curatedBuiltInSources(emptyList()),
            searchQuery = ""
        )

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            capturedHostView = androidx.compose.ui.platform.LocalView.current
            CompositionLocalProvider(
                LocalAppStrings provides AppStrings.forCode("id"),
                LocalDensity provides Density(baseDensity.density, fontScale = 1.0f)
            ) {
                HalamanTheme(darkTheme = false) {
                    Box(modifier = Modifier.size(width = 390.dp, height = 844.dp)) {
                        ExplorerScreen(
                            state = initialState.copy(searchQuery = latestQuery.value),
                            showSourcesSheet = false,
                            onOpenSourcesSheet = {},
                            onDismissSourcesSheet = {},
                            onSearchChange = { latestQuery.value = it },
                            onToggleSourceFilter = {},
                            onToggleGenreFilter = {},
                            onClearFilters = {},
                            onSyncSelected = { _, _ -> },
                            onTriggerSmartSearch = { triggeredQuery = it },
                            onSaveSmartCandidate = {},
                            onNormalizeGenresAi = {},
                            onOpenDuplicateReview = {},
                            onToggleLanguage = {},
                            onRestoreDefaultSources = {},
                            onOpenDetail = {},
                            onToggleFavorite = {},
                            onSaveManhwa = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
                            onDeleteManhwa = {},
                            onToggleSourceEnabled = { _, _ -> }
                        )
                    }
                }
            }
        }

        // FAB is visible when IME is closed
        composeTestRule.onNodeWithTag("sync_sources_fab").assertIsDisplayed()

        // Tap search input, enter query, and submit IME action
        composeTestRule.onNodeWithTag("explorer_search_input").performClick()
        composeTestRule.onNodeWithTag("explorer_search_input").performTextInput("Solo Leveling")
        composeTestRule.onNodeWithTag("explorer_search_input").performImeAction()
        composeTestRule.waitForIdle()

        // Dispatch synthetic IME open & close insets directly to the Compose host view
        val host = capturedHostView!!
        composeTestRule.runOnIdle {
            val imeOpen = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, 600))
                .build()
            ViewCompat.dispatchApplyWindowInsets(host, imeOpen)
        }
        composeTestRule.waitForIdle()

        composeTestRule.runOnIdle {
            val imeClosed = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.NONE)
                .build()
            ViewCompat.dispatchApplyWindowInsets(host, imeClosed)
        }
        composeTestRule.waitForIdle()

        // Query callback received cleanly and FAB remains healthy when IME is closed
        assertEquals("Solo Leveling", latestQuery.value)
        assertEquals("Solo Leveling", triggeredQuery)
        composeTestRule.onNodeWithTag("sync_sources_fab").assertIsDisplayed()
    }
}
