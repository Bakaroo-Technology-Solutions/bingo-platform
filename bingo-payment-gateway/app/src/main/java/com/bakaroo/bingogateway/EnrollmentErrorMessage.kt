package com.bakaroo.bingogateway

import com.bakaroo.bingogateway.sync.GatewayHttpException
import java.io.IOException

internal fun gatewayMessageForDisplay(message: String): String {
    if (!message.matches(Regex("[A-Z0-9_]{1,80}"))) return message

    return when (message) {
        "GATEWAY_INVITATION_INVALID" ->
            enrollmentFailureMessage(GatewayHttpException(409, message))
        "GATEWAY_CREDENTIAL_ALREADY_REGISTERED" ->
            enrollmentFailureMessage(GatewayHttpException(409, message))
        "DEVICE_CONFIGURATION_UNAVAILABLE" ->
            "Device setup is not available yet. Complete or recover enrollment first."
        "PENDING_ENROLLMENT_RESET_FAILED" ->
            "The saved enrollment could not be reset. No payment events were deleted; ask an Admin for help."
        "CREDENTIAL_ROTATION_FAILED" ->
            "The device credential could not be rotated. Retry later or ask an Admin to check the device."
        else ->
            "A gateway operation could not be completed. Retry, and contact an Admin if the issue continues."
    }
}

internal fun enrollmentFailureMessage(failure: Exception): String {
    val httpFailure = failure as? GatewayHttpException
    if (httpFailure != null) {
        return when {
            httpFailure.safeCode == "GATEWAY_INVITATION_INVALID" ->
                "The invitation may be expired, already used, or linked to different device details. " +
                    "Keep this saved attempt and ask an Admin to check the invitation and device record."
            httpFailure.safeCode == "GATEWAY_CREDENTIAL_ALREADY_REGISTERED" ->
                "This device key is already registered. Ask an Admin to verify the existing device record; " +
                    "do not reset this saved enrollment."
            httpFailure.status >= 500 ->
                "The backend encountered an error and may have completed registration. Retry with the same " +
                    "saved invitation and device key; ask an Admin to verify the device before resetting."
            else ->
                "The backend could not accept this enrollment. Your saved invitation and device key are " +
                    "preserved. Ask an Admin to check the invitation and device record before resetting."
        }
    }

    return when {
        failure.message == "PENDING_ENROLLMENT_KEY_MISMATCH" ->
            "The saved device key does not match this enrollment. Do not reset; ask an Admin to check the " +
                "device record."
        failure.message == "GATEWAY_ENROLLMENT_RESPONSE_INVALID" ->
            "The server response could not be verified, so registration may have completed. Retry with the " +
                "same saved invitation and device key; ask an Admin to confirm the device before resetting."
        failure is IOException ->
            "Could not reach the backend. Check the device's internet connection and backend availability, " +
                "then retry with the same saved invitation. Do not reset because the server may have received it."
        else ->
            "Enrollment could not be confirmed. Your saved invitation and device key are preserved. Retry " +
                "to recover, and ask an Admin to verify the device before resetting."
    }
}
