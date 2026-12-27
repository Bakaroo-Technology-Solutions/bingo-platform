package com.bakaroo.bingogateway

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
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
        composeRule.onNodeWithText("Environment: ${BuildConfig.ENVIRONMENT_NAME}")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Not provisioned").assertIsDisplayed()
        composeRule.onNodeWithText("Company device name").assertIsDisplayed()
        composeRule.onNodeWithText("Admin enrollment invitation").assertIsDisplayed()
        composeRule.onNodeWithText("Enroll this device").assertIsDisplayed()
        composeRule.onNodeWithText("Grant payment SMS receive permission").assertIsDisplayed()
        composeRule.onNodeWithText("Provider SMS configuration: Unavailable; sync required")
            .assertIsDisplayed()
        composeRule.onAllNodesWithText("Backend HTTPS URL", substring = true).assertCountEquals(0)
    }
}
