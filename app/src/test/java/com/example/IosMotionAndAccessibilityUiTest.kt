package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.material3.Text
import com.example.core.AppStrings
import com.example.core.LocalAppStrings
import com.example.data.backup.LocalBackupManager
import com.example.data.backup.LocalBackupSnapshot
import com.example.data.model.ReaderPreferences
import com.example.ui.components.IosButtonPhase
import com.example.ui.components.IosExpandableCard
import com.example.ui.components.IosMorphActionButton
import com.example.ui.components.IosSegmentOption
import com.example.ui.components.IosSegmentedPill
import com.example.ui.components.IosSwitch
import com.example.ui.components.LocalReduceMotion
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.theme.HalamanTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class IosMotionAndAccessibilityUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun iosSwitch_togglesStateAndExposesSwitchSemantics() {
        var checked by mutableStateOf(false)
        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                IosSwitch(
                    checked = checked,
                    onCheckedChange = { checked = it },
                    modifier = Modifier.testTag("test_ios_switch")
                )
            }
        }
        composeRule.onNodeWithTag("test_ios_switch").assertIsOff()
        composeRule.onNodeWithTag("test_ios_switch").performClick()
        assertTrue(checked)
        composeRule.onNodeWithTag("test_ios_switch").assertIsOn()
    }

    @Test
    fun iosMorphActionButton_transitionsPhasesAndGuardsDoubleClicks() {
        var phase by mutableStateOf(IosButtonPhase.IDLE)
        var clickCount = 0
        composeRule.setContent {
            HalamanTheme(darkTheme = false) {
                IosMorphActionButton(
                    label = "Continue",
                    loadingLabel = "Memuat...",
                    successLabel = "Selesai",
                    phase = phase,
                    onClick = {
                        clickCount++
                        phase = IosButtonPhase.LOADING
                    },
                    modifier = Modifier.testTag("test_morph_btn")
                )
            }
        }

        composeRule.onNodeWithTag("test_morph_btn").assertIsEnabled()
        composeRule.onNodeWithText("Continue").assertIsDisplayed()

        composeRule.onNodeWithTag("test_morph_btn").performClick()
        assertEquals(1, clickCount)
        composeRule.onNodeWithTag("test_morph_btn").assertIsNotEnabled()
        composeRule.onNodeWithText("Memuat...").assertIsDisplayed()

        phase = IosButtonPhase.SUCCESS
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Selesai").assertIsDisplayed()
        composeRule.onNodeWithTag("test_morph_btn").assertIsNotEnabled()
    }

    @Test
    fun iosSegmentedPill_slidesSelectionAndPreservesTestTags() {
        var selected by mutableStateOf("first")
        val options = listOf(
            IosSegmentOption("first", "Item 01", "seg_first"),
            IosSegmentOption("second", "Item 02", "seg_second")
        )
        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                IosSegmentedPill(
                    options = options,
                    selectedValue = selected,
                    onSelect = { selected = it }
                )
            }
        }

        composeRule.onNodeWithTag("seg_first").assertIsSelected()
        composeRule.onNodeWithTag("seg_second").performClick()
        assertEquals("second", selected)
        composeRule.onNodeWithTag("seg_second").assertIsSelected()
    }

    @Test
    fun iosExpandableCard_expandsAndCollapsesContent() {
        var expanded by mutableStateOf(false)
        composeRule.setContent {
            HalamanTheme(darkTheme = false) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    Column {
                        IosExpandableCard(
                            title = "Panduan Cepat",
                            expanded = expanded,
                            onToggle = { expanded = !expanded },
                            headerTestTag = "exp_header",
                            contentTestTag = "exp_content"
                        ) {
                            Text("Isi panduan lengkap", modifier = Modifier.testTag("exp_body_text"))
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithTag("exp_body_text").assertDoesNotExist()
        composeRule.onNodeWithTag("exp_header").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("exp_body_text").assertIsDisplayed()
        composeRule.onNodeWithTag("exp_header").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("exp_body_text").assertDoesNotExist()
    }

    @Test
    fun settingsSheet_reducedMotionSwitch_updatesPreferenceCallback() {
        var reducedMotion by mutableStateOf(false)
        composeRule.setContent {
            HalamanTheme(darkTheme = true) {
                CompositionLocalProvider(
                    LocalAppStrings provides AppStrings.forCode("id"),
                    LocalReduceMotion provides reducedMotion
                ) {
                    SettingsBottomSheet(
                        prefs = ReaderPreferences(reducedMotionMode = reducedMotion),
                        onDismiss = {},
                        onThemeModeChange = {},
                        onScheduleHoursChange = { _, _ -> },
                        onFontSizeChange = {},
                        onSurfaceModeChange = {},
                        onHideControlsOnScrollChange = {},
                        onSignOut = {},
                        onReducedMotionModeChange = { reducedMotion = it }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("settings_reduced_motion_switch")
            .performScrollTo()
            .assertIsOff()
            .performClick()
        assertTrue(reducedMotion)
        composeRule.onNodeWithTag("settings_reduced_motion_switch").assertIsOn()
    }

    @Test
    fun localBackupManager_preservesReducedMotionPreference() {
        val original = ReaderPreferences(
            lowPerformanceMode = true,
            reducedMotionMode = true
        )
        val json = LocalBackupManager.encodeBackupJson(LocalBackupSnapshot(preferences = original))
        val decoded = LocalBackupManager.decodeBackupJson(json).getOrThrow()
        assertTrue(decoded.preferences?.lowPerformanceMode == true)
        assertTrue(decoded.preferences?.reducedMotionMode == true)
    }
}
