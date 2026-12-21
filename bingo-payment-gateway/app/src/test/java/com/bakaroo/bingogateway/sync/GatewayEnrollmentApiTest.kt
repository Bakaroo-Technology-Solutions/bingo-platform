package com.bakaroo.bingogateway.sync

import com.bakaroo.bingogateway.security.CryptoVault
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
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
        val client = fakeClient(
            """{"deviceIdentifier":"$deviceId","credentialKeyId":"${signingKey.keyId}","status":"ACTIVE"}""",
        ) { request ->
            requestSeen.set(true)
            assertEquals("https", request.url.scheme)
            assertEquals("/api/v1/payment-gateway/enrollments", request.url.encodedPath)
            assertEquals(null, request.header("Authorization"))
            val payload = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
            assertEquals("single-use-test-token", org.json.JSONObject(payload).getString("enrollmentToken"))
        }

        val result = GatewayEnrollmentApi(client).enroll(
            "https://gateway.example.test",
            "single-use-test-token",
            "Test gateway",
            "0.1.0",
            signingKey,
        )

        assertEquals(deviceId, result.deviceId)
        assertTrue(requestSeen.get())
    }

    @Test
    fun enrollmentRejectsInsecureBackendBeforeSendingInvitation() {
        val requestSeen = AtomicBoolean(false)
        val api = GatewayEnrollmentApi(fakeClient("{}") { requestSeen.set(true) })

        assertThrows(IllegalArgumentException::class.java) {
            api.enroll("http://gateway.example.test", "synthetic-token", "Test gateway", "0.1.0", signingKey)
        }
        assertFalse(requestSeen.get())
    }

    private fun fakeClient(body: String, onRequest: (Request) -> Unit): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            onRequest(request)
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
}
