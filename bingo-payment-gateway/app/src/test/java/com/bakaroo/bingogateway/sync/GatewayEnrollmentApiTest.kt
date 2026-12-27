package com.bakaroo.bingogateway.sync

import com.bakaroo.bingogateway.security.CryptoVault
import com.bakaroo.bingogateway.GatewayEnvironment
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class GatewayEnrollmentApiTest {
    private val signingKey = CryptoVault.SigningKey(
        "a".repeat(64),
        "synthetic-keystore-alias",
        "synthetic-public-key",
    )

    @Test
    fun enrollmentSendsInvitationOnlyInHttpsJsonBody() {
        val deviceId = UUID.randomUUID().toString()
        val requestSeen = AtomicBoolean(false)
        val receivingAccountId = 42L
        val client = fakeClient(
            """{"deviceIdentifier":"$deviceId","credentialKeyId":"${signingKey.keyId}","paymentProvider":"TELEBIRR","receivingBankAccountId":$receivingAccountId,"assignmentVersion":1,"receivingSubscriptionId":null,"singleSimAuthorized":true,"status":"ACTIVE"}""",
        ) { request ->
            requestSeen.set(true)
            assertTrue(request.url.toString().startsWith("${GatewayEnvironment.backendBaseUrl}/"))
            assertEquals("/api/v1/payment-gateway/enrollments", request.url.encodedPath)
            assertEquals(null, request.header("Authorization"))
            val payload = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
            assertEquals("single-use-test-token", org.json.JSONObject(payload).getString("enrollmentToken"))
        }

        val result = GatewayEnrollmentApi(client).enroll(
            "single-use-test-token",
            "Test gateway",
            "0.1.0",
            signingKey,
        )

        assertEquals(deviceId, result.deviceId)
        assertEquals("TELEBIRR", result.paymentProvider)
        assertEquals(receivingAccountId, result.receivingBankAccountId)
        assertEquals(1, result.assignmentVersion)
        assertTrue(result.singleSimAuthorized)
        assertTrue(requestSeen.get())
    }

    @Test
    fun enrollmentRejectsResponseWithoutAnAuthorizedTelebirrReceivingAccount() {
        val deviceId = UUID.randomUUID().toString()
        val client = fakeClient(
            """{"deviceIdentifier":"$deviceId","credentialKeyId":"${signingKey.keyId}","status":"ACTIVE"}""",
        ) {}

        assertThrows(IllegalStateException::class.java) {
            GatewayEnrollmentApi(client).enroll(
                "single-use-test-token",
                "Test gateway",
                "0.1.0",
                signingKey,
            )
        }
    }

    @Test
    fun enrollmentRequiresEveryReturnedIdentityAndAssignmentFieldToMatch() {
        val validId = UUID.randomUUID().toString()
        val invalidResponses = listOf(
            """{"deviceIdentifier":"bad-id","credentialKeyId":"${signingKey.keyId}","paymentProvider":"TELEBIRR","receivingBankAccountId":42,"assignmentVersion":1,"receivingSubscriptionId":null,"singleSimAuthorized":true,"status":"ACTIVE"}""",
            """{"deviceIdentifier":"$validId","credentialKeyId":"wrong","paymentProvider":"TELEBIRR","receivingBankAccountId":42,"assignmentVersion":1,"receivingSubscriptionId":null,"singleSimAuthorized":true,"status":"ACTIVE"}""",
            """{"deviceIdentifier":"$validId","credentialKeyId":"${signingKey.keyId}","paymentProvider":"OTHER","receivingBankAccountId":42,"assignmentVersion":1,"receivingSubscriptionId":null,"singleSimAuthorized":true,"status":"ACTIVE"}""",
            """{"deviceIdentifier":"$validId","credentialKeyId":"${signingKey.keyId}","paymentProvider":"TELEBIRR","receivingBankAccountId":-1,"assignmentVersion":1,"receivingSubscriptionId":null,"singleSimAuthorized":true,"status":"ACTIVE"}""",
            """{"deviceIdentifier":"$validId","credentialKeyId":"${signingKey.keyId}","paymentProvider":"TELEBIRR","receivingBankAccountId":42,"assignmentVersion":0,"receivingSubscriptionId":null,"singleSimAuthorized":true,"status":"ACTIVE"}""",
            """{"deviceIdentifier":"$validId","credentialKeyId":"${signingKey.keyId}","paymentProvider":"TELEBIRR","receivingBankAccountId":42,"assignmentVersion":1,"receivingSubscriptionId":7,"singleSimAuthorized":true,"status":"ACTIVE"}""",
            """{"deviceIdentifier":"$validId","credentialKeyId":"${signingKey.keyId}","paymentProvider":"TELEBIRR","receivingBankAccountId":42,"assignmentVersion":1,"receivingSubscriptionId":7,"singleSimAuthorized":false,"status":"PENDING"}""",
        )

        invalidResponses.forEach { body ->
            assertThrows(IllegalStateException::class.java) {
                GatewayEnrollmentApi(fakeClient(body) {}).enroll("token", "name", "version", signingKey)
            }
        }
    }

    @Test
    fun enrollmentRejectsOversizedResponse() {
        val body = " ".repeat(16 * 1024 + 1)

        val failure = assertThrows(IllegalStateException::class.java) {
            GatewayEnrollmentApi(fakeClient(body) {}).enroll("token", "name", "version", signingKey)
        }

        assertEquals("GATEWAY_ENROLLMENT_RESPONSE_TOO_LARGE", failure.message)
    }

    @Test
    fun enrollmentPreservesSafeBackendRecoveryErrorCodes() {
        val api = GatewayEnrollmentApi(fakeClient(
            """{"code":"GATEWAY_INVITATION_INVALID","message":"The enrollment invitation is invalid"}""",
            httpStatus = 409,
        ) {})

        val failure = assertThrows(GatewayHttpException::class.java) {
            api.enroll("single-use-test-token", "Test gateway", "0.1.0", signingKey)
        }

        assertEquals(409, failure.status)
        assertEquals("GATEWAY_INVITATION_INVALID", failure.safeCode)
    }

    @Test
    fun enrollmentUsesBuildProfileEndpointWithoutAcceptingAUserUrl() {
        val requestSeen = AtomicBoolean(false)
        val api = GatewayEnrollmentApi(fakeClient(
            """{"deviceIdentifier":"${UUID.randomUUID()}","credentialKeyId":"${signingKey.keyId}","paymentProvider":"TELEBIRR","receivingBankAccountId":42,"assignmentVersion":1,"receivingSubscriptionId":null,"singleSimAuthorized":true,"status":"ACTIVE"}""",
        ) { request ->
            requestSeen.set(true)
            assertTrue(request.url.toString().startsWith("${GatewayEnvironment.backendBaseUrl}/"))
        })

        api.enroll("synthetic-token", "Test gateway", "0.1.0", signingKey)

        assertTrue(requestSeen.get())
    }

    private fun fakeClient(
        body: String,
        httpStatus: Int = 200,
        onRequest: (Request) -> Unit,
    ): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            onRequest(request)
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(httpStatus)
                .message(if (httpStatus in 200..299) "OK" else "Conflict")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
}
