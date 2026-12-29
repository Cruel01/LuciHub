package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.core.FirebaseInitStatus
import com.example.core.FirebaseState
import com.example.core.configureAppCheck
import com.example.core.evaluateFirebaseState
import com.example.core.getFirebaseAuthOrNull
import com.example.data.repository.HalamanRepository
import com.example.ui.screens.AuthScreen
import com.example.ui.theme.HalamanTheme
import com.google.firebase.FirebaseApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class FirebaseStartupGuardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun evaluateFirebaseState_missingConfig_skipsInitialization() {
        var initInvoked = false
        val state = evaluateFirebaseState(
            configFlag = false,
            hasResources = false,
            ensureDefaultApp = {
                initInvoked = true
                Result.success(Unit)
            }
        )
        assertFalse(initInvoked)
        assertFalse(state.isReady)
        assertEquals(FirebaseInitStatus.MISSING_CONFIG, state.status)
    }

    @Test
    fun evaluateFirebaseState_initFailure_returnsInitFailedWithoutThrowing() {
        val state = evaluateFirebaseState(
            configFlag = true,
            hasResources = true,
            ensureDefaultApp = {
                Result.failure(IllegalStateException("Default FirebaseApp is not initialized"))
            }
        )
        assertFalse(state.isReady)
        assertEquals(FirebaseInitStatus.INIT_FAILED, state.status)
        assertTrue(state.detail.contains("Default FirebaseApp"))
    }

    @Test
    fun evaluateFirebaseState_validConfigAndSuccess_returnsReady() {
        val state = evaluateFirebaseState(
            configFlag = true,
            hasResources = true,
            ensureDefaultApp = { Result.success(Unit) }
        )
        assertTrue(state.isReady)
        assertEquals(FirebaseInitStatus.READY, state.status)
    }

    @Test
    fun appHelpersAndGuestRepository_doNotCrashWhenFirebaseUnavailable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val hasDefault = runCatching { FirebaseApp.getInstance() }.isSuccess
        // Calling configureAppCheck and getFirebaseAuthOrNull must never throw regardless of init state.
        configureAppCheck(context, null)
        val auth = getFirebaseAuthOrNull(context)
        if (!hasDefault && runCatching { FirebaseApp.getInstance() }.isFailure) {
            assertNull(auth)
        }
        val guestRepo = HalamanRepository(context, isGuest = true)
        assertNotNull(guestRepo)
    }

    @Test
    fun openingTransitionOverlay_tappingDismissesImmediatelyWithoutGoogleSignIn() {
        var completed = false
        composeRule.setContent {
            HalamanTheme(darkTheme = false) {
                AuthScreen(
                    onAuthSuccess = {},
                    onContinueAsGuest = { completed = true },
                    firebaseState = FirebaseState(
                        status = FirebaseInitStatus.MISSING_CONFIG,
                        detail = ""
                    ),
                    appVersionLabel = "v1.2.0 (12)"
                )
            }
        }

        composeRule.onNodeWithTag("opening_transition_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("opening_skip_hint", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("guest_sign_in_button").assertDoesNotExist()
        composeRule.onNodeWithText("Masuk dengan Google").assertDoesNotExist()
        composeRule.onNodeWithTag("opening_transition_overlay").performClick()
        composeRule.waitForIdle()
        assertTrue(completed)
    }

    @Test
    fun openingTransitionOverlay_autoCompletesAfterShortDelay() {
        var completed = false
        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                com.example.ui.screens.OpeningTransitionOverlay(
                    onComplete = { completed = true },
                    appVersionLabel = "v1.2.0 (13)"
                )
            }
        }

        composeRule.onNodeWithTag("opening_transition_overlay").assertIsDisplayed()
        assertFalse(completed)
        composeRule.mainClock.advanceTimeBy(1100L)
        composeRule.waitForIdle()
        assertTrue(completed)
    }
}
