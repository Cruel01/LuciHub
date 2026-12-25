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
    fun authScreen_missingConfig_showsNoticeAndAllowsGuestMode() {
        var guestClicked = false
        composeRule.setContent {
            HalamanTheme(darkTheme = false) {
                AuthScreen(
                    onAuthSuccess = {},
                    onContinueAsGuest = { guestClicked = true },
                    firebaseState = FirebaseState(
                        status = FirebaseInitStatus.MISSING_CONFIG,
                        detail = "Konfigurasi google-services.json tidak ditemukan di build ini."
                    ),
                    appVersionLabel = "v1.2.0 (12)"
                )
            }
        }

        composeRule.onNodeWithTag("firebase_unavailable_notice").assertIsDisplayed()
        composeRule.onNodeWithText("Build: v1.2.0 (12)").assertIsDisplayed()
        composeRule.onNodeWithTag("guest_sign_in_button").performClick()
        assertTrue(guestClicked)
    }

    @Test
    fun authScreen_initFailed_showsFailureReason() {
        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                AuthScreen(
                    onAuthSuccess = {},
                    onContinueAsGuest = {},
                    firebaseState = FirebaseState(
                        status = FirebaseInitStatus.INIT_FAILED,
                        detail = "Instance default FirebaseApp gagal dibuat."
                    ),
                    appVersionLabel = "v1.2.0 (13)"
                )
            }
        }

        composeRule.onNodeWithTag("firebase_unavailable_notice").assertIsDisplayed()
        composeRule.onNodeWithText("Mode Tamu aktif (inisialisasi Firebase gagal pada APK ini).").assertIsDisplayed()
        composeRule.onNodeWithText("Instance default FirebaseApp gagal dibuat.").assertIsDisplayed()
    }
}
