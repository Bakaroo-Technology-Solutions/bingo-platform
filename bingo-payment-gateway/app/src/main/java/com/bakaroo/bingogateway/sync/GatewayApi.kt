package com.bakaroo.bingogateway.sync

import com.bakaroo.bingogateway.GatewayConfig
import com.bakaroo.bingogateway.AppContainer
import com.bakaroo.bingogateway.GatewayEnvironment
import com.bakaroo.bingogateway.data.EventPayload
import com.bakaroo.bingogateway.data.PaymentEvent
import com.bakaroo.bingogateway.security.CryptoVault
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject
import okio.Buffer
import java.util.concurrent.TimeUnit
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.Locale
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneId

class GatewayApi(
    private val config: GatewayConfig,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
    private val requestSigner: RequestSigner = RequestSigner { alias, bytes -> CryptoVault().sign(alias, bytes) },
) {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun upload(events: List<Pair<PaymentEvent, EventPayload>>): UploadResult {
        if (events.isEmpty()) return UploadResult(emptySet(), emptyMap())
        val items = JSONArray()
        events.forEach { (event, payload) -> items.put(JSONObject()
            .put("eventId", event.eventId).put("messageFingerprint", event.fingerprint)
            .put("source", SOURCE)
            .put("verificationStatus", VERIFICATION_STATUS)
            .put("eventKind", payload.eventKind)
            .put("transactionDirection", payload.transactionDirection)
            .put("payerPhoneNumber", payload.payerPhoneNumber ?: JSONObject.NULL)
            .put("providerTransactionReference", payload.providerReference)
            .put("normalizedTransactionReference", payload.normalizedReference)
            .put("amount", payload.amount).put("currency", payload.currency)
            .put(
                "providerTransactionTimestamp",
                payload.providerTimestampUtc?.let { Instant.ofEpochMilli(it).toString() } ?: JSONObject.NULL,
            )
            .put("smsReceivedTimestamp", Instant.ofEpochMilli(payload.smsReceivedTimestampUtc).toString())
            .put(
                "deviceCapturedTimestamp",
                payload.deviceCapturedAtUtc?.let { Instant.ofEpochMilli(it).toString() } ?: JSONObject.NULL,
            )
            .put("parserVersion", payload.parserVersion)
            .put("assignmentVersion", payload.assignmentVersion)
            .put("providerConfigurationVersion", payload.providerConfigurationVersion)
            .put("deviceSubscriptionId", payload.deviceSubscriptionId ?: JSONObject.NULL)) }
        return post("/api/v1/payment-gateway/devices/${config.deviceId}/events:batch", JSONObject().put("events", items)).use { response ->
            if (!response.isSuccessful) throw gatewayHttpException(response)
            // Server must return only IDs durably committed in its inbox. 2xx without this list is not an ACK.
            val body = response.body
            val encodedBody = readBoundedResponseBody(body, MAX_ACK_BYTES, "GATEWAY_ACK_TOO_LARGE")
            if (encodedBody.isEmpty()) throw IllegalStateException("GATEWAY_ACK_MISSING")
            val responseJson = JSONObject(encodedBody.toString(Charsets.UTF_8))
            val acked = responseJson.optJSONArray("durablyAcceptedEventIds")
                ?: throw IllegalStateException("GATEWAY_ACK_MISSING")
            val acceptedIds = (0 until acked.length())
                .mapNotNull { acked.optString(it).takeIf(String::isNotBlank) }
                .toSet()
            if (acceptedIds.size != acked.length()) {
                throw IllegalStateException("GATEWAY_ACK_INVALID")
            }
            val submittedIds = events.map { it.first.eventId }.toSet()
            if (!submittedIds.containsAll(acceptedIds)) {
                throw IllegalStateException("GATEWAY_ACK_CONTAINS_UNKNOWN_EVENT")
            }
            val results = responseJson.optJSONArray("results")
                ?: throw IllegalStateException("GATEWAY_RESULTS_MISSING")
            val rejected = mutableMapOf<String, String>()
            val suspended = mutableMapOf<String, String>()
            val retryable = mutableMapOf<String, String>()
            val resultAcceptedIds = mutableSetOf<String>()
            val resultIds = mutableSetOf<String>()
            for (index in 0 until results.length()) {
                val item = results.optJSONObject(index) ?: throw IllegalStateException("GATEWAY_RESULTS_INVALID")
                val eventId = item.optString("eventId").takeIf(String::isNotBlank)
                    ?: throw IllegalStateException("GATEWAY_RESULTS_INVALID")
                if (!submittedIds.contains(eventId) || !resultIds.add(eventId)) {
                    throw IllegalStateException("GATEWAY_RESULTS_INVALID")
                }
                when (item.optString("status")) {
                    "ACCEPTED", "DUPLICATE" -> resultAcceptedIds += eventId
                    "REJECTED", "CONFLICT" -> rejected[eventId] =
                        item.optString("errorCode").takeIf(String::isNotBlank) ?: "GATEWAY_EVENT_REJECTED"
                    "SUSPENDED" -> suspended[eventId] =
                        item.optString("errorCode").takeIf(String::isNotBlank) ?: "GATEWAY_PROCESSING_SUSPENDED"
                    "RETRY" -> retryable[eventId] =
                        item.optString("errorCode").takeIf(String::isNotBlank) ?: "GATEWAY_TEMPORARY_FAILURE"
                    else -> throw IllegalStateException("GATEWAY_RESULTS_INVALID")
                }
            }
            if (resultIds != submittedIds || resultAcceptedIds != acceptedIds
                || acceptedIds.any(rejected::containsKey)) {
                throw IllegalStateException("GATEWAY_ACK_INCOMPLETE")
            }
            UploadResult(acceptedIds, rejected, suspended, retryable)
        }
    }

    fun heartbeat(body: JSONObject): GatewayAssignmentSnapshot {
        post("/api/v1/payment-gateway/devices/${config.deviceId}/heartbeat", body).use { response ->
            if (!response.isSuccessful) throw gatewayHttpException(response)
            val bytes = readBoundedResponseBody(response.body, MAX_ACK_BYTES, "GATEWAY_HEARTBEAT_TOO_LARGE")
            val json = JSONObject(bytes.toString(Charsets.UTF_8))
            val assignment = GatewayAssignmentSnapshot(
                json.optInt("assignmentVersion", 0),
                json.optString("paymentProvider"),
                json.optLong("receivingBankAccountId", -1L),
                if (json.isNull("receivingSubscriptionId")) null
                else json.optLong("receivingSubscriptionId", -1L).takeIf { it >= 0L },
                json.optBoolean("singleSimAuthorized", false),
                json.optBoolean("providerEnabled", false),
                json.optJSONArray("authorizedSmsSenderIdentifiers")?.let { senders ->
                    (0 until senders.length()).map { index ->
                        val raw = senders.optString(index)
                        AppContainer.normalizeSender(raw)
                            ?.takeIf { it == raw.uppercase(Locale.ROOT) }
                            ?: throw IllegalStateException("GATEWAY_PROVIDER_SENDERS_INVALID")
                    }.distinct().also { normalized ->
                        if (normalized.size != senders.length()
                            || (json.optBoolean("providerEnabled", false) && normalized.isEmpty())) {
                            throw IllegalStateException("GATEWAY_PROVIDER_SENDERS_INVALID")
                        }
                    }
                } ?: throw IllegalStateException("GATEWAY_PROVIDER_SETTINGS_MISSING"),
                json.optString("currency"),
                json.optString("providerTimezone"),
                json.optString("supportedParserVersion"),
                json.optInt("providerConfigurationVersion", 0),
                json.optJSONArray("supportedParserVersions")?.let { versions ->
                    (0 until versions.length()).map { index -> versions.optString(index) }
                } ?: throw IllegalStateException("GATEWAY_PARSER_COMPATIBILITY_MISSING"),
                json.optJSONArray("deprecatedParserVersions")?.let { versions ->
                    (0 until versions.length()).map { index -> versions.optString(index) }
                } ?: emptyList(),
            )
            if (assignment.assignmentVersion < 1
                || !assignment.paymentProvider.equals("TELEBIRR", ignoreCase = true)
                || assignment.receivingBankAccountId <= 0L
                || assignment.currency != "ETB"
                || assignment.supportedParserVersion != AppContainer.TELEBIRR_PARSER_VERSION
                || AppContainer.TELEBIRR_PARSER_VERSION !in assignment.supportedParserVersions
                || runCatching { ZoneId.of(assignment.providerTimezone) }.isFailure
                || assignment.providerConfigurationVersion < 1) {
                throw IllegalStateException("GATEWAY_HEARTBEAT_ASSIGNMENT_INVALID")
            }
            return assignment
        }
    }

    fun rotateCredential(publicKeyBase64: String): String {
        val path = "/api/v1/payment-gateway/devices/${config.deviceId}/credential:rotate"
        return post(path, JSONObject().put("publicKeyBase64", publicKeyBase64)).use { response ->
            if (!response.isSuccessful) throw gatewayHttpException(response)
            val body = response.body
            val bytes = readBoundedResponseBody(body, MAX_ACK_BYTES, "GATEWAY_ACK_TOO_LARGE")
            JSONObject(bytes.toString(Charsets.UTF_8)).getString("credentialKeyId")
        }
    }

    private fun post(path: String, json: JSONObject) : okhttp3.Response {
        val timestamp = System.currentTimeMillis().toString()
        val nonce = UUID.randomUUID().toString()
        val body = json.toString().toByteArray(StandardCharsets.UTF_8)
        val keyId = config.credentialKeyId
        val requestBuilder = Request.Builder()
            .url(GatewayEnvironment.backendBaseUrl + path)
            .header("Accept", "application/json")
            .post(body.toRequestBody(jsonType))
        val canonical = canonicalRequest("POST", requestBuilder.build().url.encodedPath,
            timestamp, nonce, keyId, body)
        val signature = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(requestSigner.sign(config.signingKeyAlias, canonical))
        val request = requestBuilder
            .header("X-Gateway-Device-Id", config.deviceId)
            .header("X-Gateway-Key-Id", keyId)
            .header("X-Gateway-Timestamp", timestamp)
            .header("X-Gateway-Nonce", nonce)
            .header("X-Gateway-Signature", signature)
            .build()
        return http.newCall(request).execute()
    }

    private fun canonicalRequest(
        method: String,
        path: String,
        timestamp: String,
        nonce: String,
        keyId: String,
        body: ByteArray,
    ): ByteArray {
        val bodyHash = MessageDigest.getInstance("SHA-256").digest(body)
            .joinToString("") { "%02x".format(it) }
        return "$method\n$path\n$timestamp\n$nonce\n$keyId\n$bodyHash".toByteArray(StandardCharsets.UTF_8)
    }

    companion object {
        const val SOURCE = "TELEBIRR_SMS_UNTRUSTED"
        const val VERIFICATION_STATUS = "UNVERIFIED"
        private const val MAX_ACK_BYTES = 64 * 1024L
    }
}

internal fun gatewayHttpException(response: okhttp3.Response): GatewayHttpException {
    val fallback = "GATEWAY_HTTP_${response.code}"
    val safeCode = runCatching {
        response.body.let { body ->
            val bytes = readBoundedResponseBody(body, 64 * 1024L, "GATEWAY_ERROR_TOO_LARGE")
            JSONObject(bytes.toString(Charsets.UTF_8)).optString("code")
                .takeIf { it.matches(Regex("[A-Z0-9_]{1,80}")) }
        }
    }.getOrNull() ?: fallback
    return GatewayHttpException(response.code, safeCode)
}

data class UploadResult(
    val durablyAcceptedEventIds: Set<String>,
    val permanentRejections: Map<String, String>,
    val suspendedEvents: Map<String, String> = emptyMap(),
    val retryableEvents: Map<String, String> = emptyMap(),
)

data class GatewayAssignmentSnapshot(
    val assignmentVersion: Int,
    val paymentProvider: String,
    val receivingBankAccountId: Long,
    val receivingSubscriptionId: Long?,
    val singleSimAuthorized: Boolean,
    val providerEnabled: Boolean,
    val authorizedSmsSenderIdentifiers: List<String>,
    val currency: String,
    val providerTimezone: String,
    val supportedParserVersion: String,
    val providerConfigurationVersion: Int,
    val supportedParserVersions: List<String>,
    val deprecatedParserVersions: List<String>,
)

fun interface RequestSigner {
    fun sign(alias: String, canonicalRequest: ByteArray): ByteArray
}

class GatewayHttpException(val status: Int, val safeCode: String) : Exception(safeCode)

internal fun readBoundedResponseBody(body: ResponseBody, maxBytes: Long, errorCode: String): ByteArray {
    if (body.contentLength() > maxBytes) throw IllegalStateException(errorCode)
    val source = body.source()
    val buffer = Buffer()
    while (buffer.size <= maxBytes) {
        val remaining = maxBytes + 1 - buffer.size
        if (source.read(buffer, remaining) == -1L) break
    }
    if (buffer.size > maxBytes) throw IllegalStateException(errorCode)
    return buffer.readByteArray()
}
