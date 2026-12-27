package com.bakaroo.bingogateway

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GatewayEnvironmentScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun registrationShowsBuildEnvironmentAndHasNoBackendUrlInput() {
        composeRule.onNodeWithText("Manage device").performScrollTo().performClick()
        composeRule.onNodeWithText("Environment: ${BuildConfig.ENVIRONMENT_NAME}")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Device registration").assertIsDisplayed()
        composeRule.onAllNodesWithText("Backend HTTPS URL", substring = true).assertCountEquals(0)
    }

    @Test
    fun statusSeparatesEventHistoryAndDeviceSetup() {
        composeRule.onNodeWithText("Gateway status").assertIsDisplayed()
        composeRule.onNodeWithText("View event history").performScrollTo().performClick()
        composeRule.onNodeWithText("Recent payment events (reference masked)").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("Manage device").performScrollTo().performClick()
        composeRule.onNodeWithText("Company device operations").assertIsDisplayed()
    }
}
