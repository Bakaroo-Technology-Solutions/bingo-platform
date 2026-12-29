package com.bakaroo.bingogateway

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GatewayEnvironmentScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun registrationShowsBuildEnvironmentAndHasNoBackendUrlInput() {
        composeRule.onNodeWithTag("gateway-screen-list")
            .performScrollToNode(hasText("Manage device"))
        composeRule.onNodeWithText("Manage device").performClick()
        composeRule.onNodeWithText("Environment", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText(BuildConfig.ENVIRONMENT_NAME, substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Device registration").assertIsDisplayed()
        composeRule.onAllNodesWithText("Backend HTTPS URL", substring = true).assertCountEquals(0)
    }

    @Test
    fun statusKeepsDeviceSetupActionWithStatusAndEventHistorySeparate() {
        assertEquals("http://10.0.2.2:8080", GatewayEnvironment.backendBaseUrl)
        composeRule.onNodeWithText("Gateway status").assertIsDisplayed()
        val diagnostics = "Diagnostics: ${GatewayEnvironment.backendHost} • app ${BuildConfig.VERSION_NAME}"
        composeRule.onNodeWithTag("gateway-screen-list")
            .performScrollToNode(hasText(diagnostics, substring = true))
        composeRule.onNodeWithText(diagnostics, substring = true).assertIsDisplayed()
        composeRule.onAllNodesWithText("Device setup").assertCountEquals(0)
        composeRule.onNodeWithTag("gateway-screen-list")
            .performScrollToNode(hasText("View all payment events"))
        composeRule.onNodeWithText("View all payment events").performClick()
        composeRule.onNodeWithText("Recent payment events").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithTag("gateway-screen-list")
            .performScrollToNode(hasText("Manage device"))
        composeRule.onNodeWithText("Manage device").performClick()
        composeRule.onNodeWithText("Company device operations").assertIsDisplayed()
    }
}
