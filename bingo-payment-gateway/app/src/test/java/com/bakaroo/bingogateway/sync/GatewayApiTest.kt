package com.bakaroo.bingogateway.sync

import com.bakaroo.bingogateway.AppContainer
import com.bakaroo.bingogateway.GatewayConfig
import com.bakaroo.bingogateway.GatewayEnvironment
import com.bakaroo.bingogateway.data.EventPayload
import com.bakaroo.bingogateway.data.PaymentEvent
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference

class GatewayApiTest {
    private val config = GatewayConfig(
        deviceId = "gateway-test-01",
        credentialKeyId = "a".repeat(64),
        signingKeyAlias = "synthetic-test-key",
        allowedSenderIds = setOf("TELEBIRR"),
        paymentProvider = "TELEBIRR",
        receivingBankAccountId = 42L,
        authorizedSubscriptionId = 7L,
        assignmentVersion = 3,
    )
    private val event = PaymentEvent(
        eventId = "event-test-01",
        fingerprint = "a".repeat(64),
        encryptedPayload = byteArrayOf(1),
        receivedAtUtc = 1_700_000_000_000L,
    )
    private val payload = EventPayload(
        providerReference = "SYNTHETIC-123456",
        normalizedReference = "SYNTHETIC123456",
        amount = "25.00",
        currency = "ETB",
        providerTimestampUtc = 1_700_000_000_000L,
        smsReceivedTimestampUtc = 1_700_000_000_000L,
        payerPhoneNumber = "+251911223344",
        assignmentVersion = 3,
        deviceSubscriptionId = 7L,
        deviceCapturedAtUtc = 1_700_000_002_000L,
    )

    @Test
    fun uploadsUntrustedEvidenceAndReturnsOnlyDurablyAcceptedIds() {
        val captured = AtomicReference<Request>()
        val signedPayload = AtomicReference<Pair<String, ByteArray>>()
        val api = apiWith(
            responseBody = """{"durablyAcceptedEventIds":["event-test-01"],"results":[{"eventId":"event-test-01","status":"ACCEPTED"}]}""",
            onRequest = captured::set,
            onSigned = { alias, bytes -> signedPayload.set(alias to bytes) },
        )

        assertEquals(setOf("event-test-01"), api.upload(listOf(event to payload)).durablyAcceptedEventIds)

        val request = captured.get()
        assertTrue(request.url.toString().startsWith("${GatewayEnvironment.backendBaseUrl}/"))
        assertEquals(null, request.header("Authorization"))
        assertEquals(config.deviceId, request.header("X-Gateway-Device-Id"))
        assertEquals(config.credentialKeyId, request.header("X-Gateway-Key-Id"))
        assertEquals("AQ", request.header("X-Gateway-Signature"))
        assertEquals(
            "/api/v1/payment-gateway/devices/gateway-test-01/events:batch",
            request.url.encodedPath,
        )
        val body = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
        val uploadedEvent = JSONObject(body).getJSONArray("events").getJSONObject(0)
        assertEquals(GatewayApi.SOURCE, uploadedEvent.getString("source"))
        assertEquals(GatewayApi.VERIFICATION_STATUS, uploadedEvent.getString("verificationStatus"))
        assertEquals(event.eventId, uploadedEvent.getString("eventId"))
        assertEquals("INCOMING", uploadedEvent.getString("transactionDirection"))
        assertEquals("+251911223344", uploadedEvent.getString("payerPhoneNumber"))
        assertEquals(3, uploadedEvent.getInt("assignmentVersion"))
        assertEquals(7L, uploadedEvent.getLong("deviceSubscriptionId"))
        assertEquals("2023-11-14T22:13:20Z", uploadedEvent.getString("providerTransactionTimestamp"))
        assertEquals("2023-11-14T22:13:20Z", uploadedEvent.getString("smsReceivedTimestamp"))
        assertEquals("2023-11-14T22:13:22Z", uploadedEvent.getString("deviceCapturedTimestamp"))
        val expectedBodyHash = MessageDigest.getInstance("SHA-256").digest(body.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val canonical = String(signedPayload.get().second, StandardCharsets.UTF_8)
        assertEquals(config.signingKeyAlias, signedPayload.get().first)
        assertTrue(canonical.contains("\n${request.url.encodedPath}\n"))
        assert(canonical.endsWith("\n${config.credentialKeyId}\n$expectedBodyHash"))
    }

    @Test
    fun emptyUploadDoesNotMakeNetworkRequest() {
        val api = apiWith("", onRequest = { throw AssertionError("unexpected request") })

        assertEquals(UploadResult(emptySet(), emptyMap()), api.upload(emptyList()))
    }

    @Test
    fun uploadReturnsSuspendedAndRetryableEventsSeparately() {
        val api = apiWith(
            """{"durablyAcceptedEventIds":[],"results":[{"eventId":"event-test-01","status":"SUSPENDED"},{"eventId":"event-test-02","status":"RETRY"}]}""",
        )

        val result = api.upload(listOf(event to payload, event.copy(eventId = "event-test-02") to payload))

        assertEquals(mapOf("event-test-01" to "GATEWAY_PROCESSING_SUSPENDED"), result.suspendedEvents)
        assertEquals(mapOf("event-test-02" to "GATEWAY_TEMPORARY_FAILURE"), result.retryableEvents)
    }

    @Test
    fun uploadRejectsMissingAndMalformedAcknowledgementSections() {
        listOf("{}", """{"durablyAcceptedEventIds":[]}""", """{"durablyAcceptedEventIds":[""],"results":[]}""")
            .forEach { response ->
                assertThrows(IllegalStateException::class.java) { apiWith(response).upload(listOf(event to payload)) }
            }
    }

    @Test
    fun uploadRejectsDuplicateOrIncompleteResults() {
        val responses = listOf(
            """{"durablyAcceptedEventIds":["event-test-01"],"results":[{"eventId":"event-test-01","status":"ACCEPTED"},{"eventId":"event-test-01","status":"DUPLICATE"}]}""",
            """{"durablyAcceptedEventIds":[],"results":[]}""",
        )
        responses.forEach { response ->
            assertThrows(IllegalStateException::class.java) { apiWith(response).upload(listOf(event to payload)) }
        }
    }

    @Test
    fun uploadPropagatesSafeHttpError() {
        val api = apiWith("""{"code":"GATEWAY_DEVICE_SUSPENDED"}""", status = 423)

        val failure = assertThrows(GatewayHttpException::class.java) { api.upload(listOf(event to payload)) }

        assertEquals(423, failure.status)
        assertEquals("GATEWAY_DEVICE_SUSPENDED", failure.safeCode)
    }

    @Test
    fun rejectsAcknowledgementsForEventsThatWereNotSubmitted() {
        val api = apiWith("""{"durablyAcceptedEventIds":["unexpected-event"],"results":[]}""")

        assertThrows(IllegalStateException::class.java) {
            api.upload(listOf(event to payload))
        }
    }

    @Test
    fun reportsPermanentAssignmentRejectionsForQuarantine() {
        val api = apiWith(
            """{"durablyAcceptedEventIds":[],"results":[{"eventId":"event-test-01","status":"REJECTED","errorCode":"GATEWAY_SIM_ASSIGNMENT_MISMATCH"}]}""",
        )

        assertEquals(
            mapOf("event-test-01" to "GATEWAY_SIM_ASSIGNMENT_MISMATCH"),
            api.upload(listOf(event to payload)).permanentRejections,
        )
    }

    @Test
    fun acceptsPartialBatchResultsAndKeepsRejectedEventsSeparate() {
        val second = event.copy(eventId = "event-test-02")
        val api = apiWith(
            """{"durablyAcceptedEventIds":["event-test-01"],"results":[{"eventId":"event-test-01","status":"DUPLICATE"},{"eventId":"event-test-02","status":"REJECTED","errorCode":"INVALID_EVENT"}]}""",
        )

        val result = api.upload(listOf(event to payload, second to payload))

        assertEquals(setOf("event-test-01"), result.durablyAcceptedEventIds)
        assertEquals(mapOf("event-test-02" to "INVALID_EVENT"), result.permanentRejections)
    }

    @Test
    fun rejectsAcknowledgementThatReportsOneEventAsBothAcceptedAndRejected() {
        val api = apiWith(
            """{"durablyAcceptedEventIds":["event-test-01"],"results":[{"eventId":"event-test-01","status":"REJECTED","errorCode":"INVALID_EVENT"}]}""",
        )

        assertThrows(IllegalStateException::class.java) {
            api.upload(listOf(event to payload))
        }
    }

    @Test
    fun rejectsUnknownResultStatusesWithoutAcknowledgingTheEvent() {
        val api = apiWith(
            """{"durablyAcceptedEventIds":[],"results":[{"eventId":"event-test-01","status":"PENDING"}]}""",
        )

        assertThrows(IllegalStateException::class.java) {
            api.upload(listOf(event to payload))
        }
    }

    @Test
    fun heartbeatReturnsTheCurrentAdminAssignedReceivingScope() {
        val api = apiWith(
            """{"assignmentVersion":4,"paymentProvider":"TELEBIRR","receivingBankAccountId":43,"receivingSubscriptionId":7,"singleSimAuthorized":false,"providerEnabled":true,"authorizedSmsSenderIdentifiers":["127"],"currency":"ETB","providerTimezone":"Africa/Addis_Ababa","supportedParserVersion":"telebirr-incoming-template-v3","providerConfigurationVersion":2,"supportedParserVersions":["telebirr-incoming-template-v1","telebirr-incoming-template-v2","telebirr-incoming-template-v3"],"deprecatedParserVersions":["telebirr-incoming-template-v1","telebirr-incoming-template-v2"]}""",
        )

        val assignment = api.heartbeat(org.json.JSONObject())

        assertEquals(4, assignment.assignmentVersion)
        assertEquals(43L, assignment.receivingBankAccountId)
        assertEquals(7L, assignment.receivingSubscriptionId)
        assertTrue(assignment.providerEnabled)
        assertEquals(listOf("127"), assignment.authorizedSmsSenderIdentifiers)
        assertEquals("ETB", assignment.currency)
        assertEquals("Africa/Addis_Ababa", assignment.providerTimezone)
        assertEquals(AppContainer.TELEBIRR_PARSER_VERSION, assignment.supportedParserVersion)
        assertEquals(2, assignment.providerConfigurationVersion)
        assertTrue("telebirr-incoming-template-v3" in assignment.supportedParserVersions)
        assertEquals(2, assignment.deprecatedParserVersions.size)
    }

    @Test
    fun heartbeatRejectsInvalidOrUnsupportedProviderConfiguration() {
        val api = apiWith(
            """{"assignmentVersion":4,"paymentProvider":"TELEBIRR","receivingBankAccountId":43,"receivingSubscriptionId":7,"singleSimAuthorized":false,"providerEnabled":true,"authorizedSmsSenderIdentifiers":["127-extra"],"currency":"ETB","providerTimezone":"Africa/Addis_Ababa","supportedParserVersion":"unknown","providerConfigurationVersion":2,"supportedParserVersions":["telebirr-incoming-template-v3"]}""",
        )

        assertThrows(IllegalStateException::class.java) {
            api.heartbeat(JSONObject())
        }
    }

    @Test
    fun heartbeatSupportsSingleSimAndOptionalDeprecatedParserVersions() {
        val api = apiWith(
            """{"assignmentVersion":4,"paymentProvider":"telebirr","receivingBankAccountId":43,"receivingSubscriptionId":null,"singleSimAuthorized":true,"providerEnabled":false,"authorizedSmsSenderIdentifiers":[],"currency":"ETB","providerTimezone":"Africa/Addis_Ababa","supportedParserVersion":"${AppContainer.TELEBIRR_PARSER_VERSION}","providerConfigurationVersion":2,"supportedParserVersions":["${AppContainer.TELEBIRR_PARSER_VERSION}"]}""",
        )

        val assignment = api.heartbeat(JSONObject())

        assertEquals(null, assignment.receivingSubscriptionId)
        assertTrue(assignment.singleSimAuthorized)
        assertTrue(assignment.deprecatedParserVersions.isEmpty())
    }

    @Test
    fun rotateCredentialReturnsBackendKeyId() {
        val api = apiWith("""{"credentialKeyId":"rotated-key"}""")

        assertEquals("rotated-key", api.rotateCredential("public-key"))
    }

    @Test
    fun httpErrorCodesAreSanitizedAndFallBackToStatus() {
        val unsafe = response("""{"code":"unsafe-value"}""", 400)
        val missing = response("not-json", 502)

        assertEquals("GATEWAY_HTTP_400", gatewayHttpException(unsafe).safeCode)
        assertEquals("GATEWAY_HTTP_502", gatewayHttpException(missing).safeCode)
    }

    @Test
    fun legacyQueuedPayloadWithoutAssignmentVersionIsNotSilentlyBound() {
        val legacyPayload = """
            {"providerReference":"SYNTHETIC-123","normalizedReference":"SYNTHETIC123",
             "amount":"25.00","currency":"ETB","providerTimestampUtc":null,
             "smsReceivedTimestampUtc":1700000000000}
        """.trimIndent().toByteArray()

        assertEquals(0, EventPayload.decode(legacyPayload).assignmentVersion)
    }

    @Test
    fun rejectsOversizedResponseWhenContentLengthIsUnknown() {
        val body = object : ResponseBody() {
            private val content = Buffer().writeUtf8("123456789")

            override fun contentType() = "text/plain".toMediaType()
            override fun contentLength() = -1L
            override fun source() = content
        }

        assertThrows(IllegalStateException::class.java) {
            readBoundedResponseBody(body, 8, "RESPONSE_TOO_LARGE")
        }
    }

    private fun apiWith(
        responseBody: String,
        status: Int = 200,
        onRequest: (Request) -> Unit = {},
        onSigned: (String, ByteArray) -> Unit = { _, _ -> },
    ): GatewayApi {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                onRequest(request)
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message(if (status in 200..299) "OK" else "Error")
                    .body(responseBody.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        return GatewayApi(config, client, RequestSigner { alias, bytes ->
            onSigned(alias, bytes)
            byteArrayOf(1)
        })
    }

    private fun response(body: String, status: Int): Response = Response.Builder()
        .request(Request.Builder().url("https://test.invalid/").build())
        .protocol(Protocol.HTTP_1_1)
        .code(status)
        .message("Error")
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()
}
