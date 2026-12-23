package com.bakaroo.bingogateway.sync

import com.bakaroo.bingogateway.security.CryptoVault
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

class GatewayEnrollmentApi(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
) {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun enroll(
        backendUrl: String,
        invitationToken: String,
        displayName: String,
        applicationVersion: String,
        signingKey: CryptoVault.SigningKey,
    ): EnrollmentResult {
        val uri = URI(backendUrl.trim())
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
            && uri.userInfo == null && uri.query == null && uri.fragment == null) {
            "Backend enrollment requires a valid HTTPS URL"
        }
        val url = uri.toString().trimEnd('/') + "/api/v1/payment-gateway/enrollments"
        val body = JSONObject()
            .put("enrollmentToken", invitationToken)
            .put("displayName", displayName)
            .put("applicationVersion", applicationVersion)
            .put("publicKeyBase64", signingKey.publicKeyBase64)
            .toString()
            .toRequestBody(jsonType)
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .post(body)
            .build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw GatewayHttpException(response.code, "ENROLLMENT_HTTP_${response.code}")
            val responseBody = response.body
            val bytes = readBoundedResponseBody(
                responseBody,
                MAX_RESPONSE_BYTES,
                "GATEWAY_ENROLLMENT_RESPONSE_TOO_LARGE",
            )
            val json = JSONObject(bytes.toString(Charsets.UTF_8))
            val deviceId = json.optString("deviceIdentifier")
            val keyId = json.optString("credentialKeyId")
            val provider = json.optString("paymentProvider")
            val receivingAccountId = json.optLong("receivingBankAccountId", -1L)
            val assignmentVersion = json.optInt("assignmentVersion", 0)
            val receivingSubscriptionId = if (json.isNull("receivingSubscriptionId")) null
                else json.optLong("receivingSubscriptionId", -1L).takeIf { it >= 0L }
            val singleSimAuthorized = json.optBoolean("singleSimAuthorized", false)
            if (!deviceId.matches(Regex("[0-9a-fA-F-]{36}")) || keyId != signingKey.keyId
                || json.optString("status") != "ACTIVE"
                || !provider.equals("TELEBIRR", ignoreCase = true)
                || receivingAccountId <= 0L || assignmentVersion < 1
                || (receivingSubscriptionId != null) == singleSimAuthorized) {
                throw IllegalStateException("GATEWAY_ENROLLMENT_RESPONSE_INVALID")
            }
            EnrollmentResult(deviceId, keyId, provider, receivingAccountId, assignmentVersion,
                receivingSubscriptionId, singleSimAuthorized)
        }
    }

    data class EnrollmentResult(
        val deviceId: String,
        val credentialKeyId: String,
        val paymentProvider: String,
        val receivingBankAccountId: Long,
        val assignmentVersion: Int,
        val receivingSubscriptionId: Long?,
        val singleSimAuthorized: Boolean,
    )

    companion object {
        private const val MAX_RESPONSE_BYTES = 16 * 1024L
    }
}
