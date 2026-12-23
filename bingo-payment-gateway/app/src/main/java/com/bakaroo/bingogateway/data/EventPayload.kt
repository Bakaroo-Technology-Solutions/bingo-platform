package com.bakaroo.bingogateway.data

import org.json.JSONObject

data class EventPayload(
    val providerReference: String,
    val normalizedReference: String,
    val amount: String,
    val currency: String,
    val providerTimestampUtc: Long?,
    val smsReceivedTimestampUtc: Long,
    val parserVersion: String = "legacy-unknown",
    val eventKind: String = "PAYMENT",
    val transactionDirection: String = "INCOMING",
    val payerPhoneNumber: String? = null,
    val assignmentVersion: Int = 0,
    val deviceSubscriptionId: Long? = null,
    val providerConfigurationVersion: Int = 0,
    val deviceCapturedAtUtc: Long? = null,
) {
    fun encode(): ByteArray = JSONObject().put("providerReference", providerReference)
        .put("normalizedReference", normalizedReference).put("amount", amount).put("currency", currency)
        .put("providerTimestampUtc", providerTimestampUtc ?: JSONObject.NULL)
        .put("smsReceivedTimestampUtc", smsReceivedTimestampUtc)
        .put("parserVersion", parserVersion)
        .put("eventKind", eventKind)
        .put("transactionDirection", transactionDirection)
        .put("payerPhoneNumber", payerPhoneNumber ?: JSONObject.NULL)
        .put("assignmentVersion", assignmentVersion)
        .put("deviceSubscriptionId", deviceSubscriptionId ?: JSONObject.NULL)
        .put("providerConfigurationVersion", providerConfigurationVersion)
        .put("deviceCapturedAtUtc", deviceCapturedAtUtc ?: JSONObject.NULL)
        .toString().toByteArray(Charsets.UTF_8)

    companion object {
        fun decode(bytes: ByteArray) = JSONObject(String(bytes, Charsets.UTF_8)).let {
            EventPayload(
                it.getString("providerReference"),
                it.getString("normalizedReference"),
                it.getString("amount"),
                it.getString("currency"),
                if (it.isNull("providerTimestampUtc")) null else it.getLong("providerTimestampUtc"),
                it.getLong("smsReceivedTimestampUtc"),
                it.optString("parserVersion", "legacy-unknown").ifBlank { "legacy-unknown" },
                it.optString("eventKind", "PAYMENT").ifBlank { "PAYMENT" },
                it.optString("transactionDirection", "INCOMING").ifBlank { "INCOMING" },
                if (it.isNull("payerPhoneNumber")) null else it.getString("payerPhoneNumber"),
                it.optInt("assignmentVersion", 0),
                if (it.isNull("deviceSubscriptionId")) null else it.getLong("deviceSubscriptionId"),
                it.optInt("providerConfigurationVersion", 0),
                if (it.isNull("deviceCapturedAtUtc")) null else it.getLong("deviceCapturedAtUtc"),
            )
        }
    }
}
