package com.bakaroo.bingogateway

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.Room
import androidx.core.content.edit
import com.bakaroo.bingogateway.data.GatewayDatabase
import com.bakaroo.bingogateway.security.CryptoVault
import org.json.JSONObject
import org.json.JSONArray
import java.util.Base64
import java.time.ZoneId

data class GatewayConfig(
    val deviceId: String,
    val credentialKeyId: String,
    val signingKeyAlias: String,
    val allowedSenderIds: Set<String>,
    val environmentId: String = BuildConfig.ENVIRONMENT_ID,
    val environmentConflict: Boolean = false,
    val credentialRevoked: Boolean = false,
    val paymentProvider: String? = null,
    val receivingBankAccountId: Long? = null,
    val authorizedSubscriptionId: Long? = null,
    val singleSimAuthorized: Boolean = false,
    val assignmentVersion: Int = 0,
    val providerEnabled: Boolean = false,
    val providerCurrency: String? = null,
    val providerTimezone: String? = null,
    val supportedParserVersion: String? = null,
    val providerConfigurationVersion: Int = 0,
    val supportedParserVersions: Set<String> = emptySet(),
) {
    val configured get() = environmentId == BuildConfig.ENVIRONMENT_ID
        && !environmentConflict
        && deviceId.isNotBlank() && credentialKeyId.matches(Regex("[0-9a-f]{64}"))
        && signingKeyAlias.isNotBlank()
        && !credentialRevoked
        && paymentProvider.equals("TELEBIRR", ignoreCase = true)
        && receivingBankAccountId != null && receivingBankAccountId > 0
        && assignmentVersion >= 0

    val providerConfigurationValid: Boolean get() = providerEnabled
        && allowedSenderIds.isNotEmpty()
        && providerCurrency == "ETB"
        && providerTimezone?.let { runCatching { ZoneId.of(it) }.isSuccess } == true
        && supportedParserVersion == AppContainer.TELEBIRR_PARSER_VERSION
        && (supportedParserVersions.isEmpty() || supportedParserVersions.contains(supportedParserVersion))
        && providerConfigurationVersion > 0

    fun acceptsSmsOriginatingAddress(originatingAddress: String?): Boolean =
        providerConfigurationValid
            && AppContainer.normalizeSender(originatingAddress)?.let(allowedSenderIds::contains) == true

    val receivingAssignmentConfigured: Boolean get() =
        assignmentVersion > 0 && ((authorizedSubscriptionId != null) xor singleSimAuthorized)

    fun acceptsReceivingSubscription(subscriptionId: Long?): Boolean =
        if (authorizedSubscriptionId != null) {
            subscriptionId == authorizedSubscriptionId
        } else {
            singleSimAuthorized
        }

    fun acceptsSnapshotVersions(assignment: Int, providerConfiguration: Int): Boolean =
        assignment >= assignmentVersion && providerConfiguration >= providerConfigurationVersion

}

data class PendingGatewayEnrollment(
    val invitationToken: String,
    val displayName: String,
    val applicationVersion: String,
    val signingKeyId: String,
)

class AppContainer(context: Context) {
    val crypto = CryptoVault()
    val database: GatewayDatabase = Room.databaseBuilder(context, GatewayDatabase::class.java, "gateway-events.db")
        .addMigrations(GatewayDatabase.MIGRATION_1_2).build()
    private val preferences = context.getSharedPreferences("gateway-config", Context.MODE_PRIVATE)
    private val configKey = "encrypted_config_v1"
    private val pendingRotationKey = "encrypted_pending_rotation_v1"
    private val pendingEnrollmentKey = "encrypted_pending_enrollment_v1"
    private val pendingEnrollmentRequestKey = "encrypted_pending_enrollment_request_v1"

    fun hasStoredConfig(): Boolean = preferences.contains(configKey)

    fun config(): GatewayConfig? = runCatching {
        val stored = preferences.getString(configKey, null) ?: return null
        JSONObject(String(crypto.decrypt(Base64.getDecoder().decode(stored)), Charsets.UTF_8)).let {
            val storedEnvironmentId = it.optString("environmentId").takeIf(String::isNotBlank)
            val legacyBackendUrl = it.optString("url").takeIf(String::isNotBlank)
            val storedBackendOrigin = it.optString("backendOrigin").takeIf(String::isNotBlank)
            val environmentConflict = !GatewayEnvironment.persistedConfigurationMatches(
                storedEnvironmentId,
                legacyBackendUrl,
                storedBackendOrigin,
            )
            val keyAlias = it.optString("signingKeyAlias")
            val credentialRevoked = it.optBoolean("credentialRevoked", false)
            val hasUnsupportedLegacyCredential =
                keyAlias.isBlank() && it.optString("credential").isNotBlank()
            if (keyAlias.isBlank() && !credentialRevoked
                && !environmentConflict && !hasUnsupportedLegacyCredential) return@let null
            val storedSenders = it.optJSONArray("allowedSenderIds") ?: JSONArray()
            val senders = (0 until storedSenders.length())
                .mapNotNull { index -> normalizeSender(storedSenders.optString(index)) }
                .toSet()
            val loadedConfig = GatewayConfig(
                deviceId = it.getString("deviceId"),
                credentialKeyId = it.optString("credentialKeyId"),
                signingKeyAlias = keyAlias,
                allowedSenderIds = senders,
                environmentId = if (environmentConflict) storedEnvironmentId ?: "legacy"
                    else BuildConfig.ENVIRONMENT_ID,
                environmentConflict = environmentConflict,
                credentialRevoked = credentialRevoked,
                paymentProvider = it.optString("paymentProvider").takeIf(String::isNotBlank),
                receivingBankAccountId = it.optLong("receivingBankAccountId")
                    .takeIf { accountId -> accountId > 0 },
                authorizedSubscriptionId = if (it.isNull("authorizedSubscriptionId")) null
                else it.optLong("authorizedSubscriptionId", -1L)
                    .takeIf { subscriptionId -> subscriptionId >= 0 },
                singleSimAuthorized = it.optBoolean("singleSimAuthorized", false),
                assignmentVersion = it.optInt("assignmentVersion", 0),
                providerEnabled = it.optBoolean("providerEnabled", false),
                providerCurrency = it.optString("providerCurrency").takeIf(String::isNotBlank),
                providerTimezone = it.optString("providerTimezone").takeIf(String::isNotBlank),
                supportedParserVersion = it.optString("supportedParserVersion").takeIf(String::isNotBlank),
                providerConfigurationVersion = it.optInt("providerConfigurationVersion", 0),
                supportedParserVersions = it.optJSONArray("supportedParserVersions")?.let { versions ->
                    (0 until versions.length()).map { index -> versions.optString(index) }.toSet()
                } ?: emptySet(),
            )
            if (environmentConflict) {
                recordDiagnostic("BACKEND_ENVIRONMENT_MISMATCH")
                return@let loadedConfig
            }
            if (hasUnsupportedLegacyCredential) {
                recordDiagnostic("LEGACY_BEARER_CREDENTIAL_UNSUPPORTED")
                return@let null
            }
            if (loadedConfig.signingKeyAlias.isNotBlank()
                && !crypto.hasSigningKey(loadedConfig.signingKeyAlias)) {
                recordDiagnostic("SIGNING_KEY_UNAVAILABLE")
                loadedConfig.copy(signingKeyAlias = "")
            } else {
                if (storedEnvironmentId != BuildConfig.ENVIRONMENT_ID
                    || legacyBackendUrl != null || storedBackendOrigin == null) {
                    persistConfig(loadedConfig)
                    recordDiagnostic("BACKEND_PROFILE_MIGRATED")
                }
                loadedConfig
            }
        }
    }.onFailure { recordDiagnostic("CONFIG_DECRYPTION_FAILED") }.getOrNull()

    fun saveConfig(config: GatewayConfig) {
        persistConfig(validateConfig(config))
        recordDiagnostic("CONFIGURATION_SAVED")
    }

    fun saveEnrolledConfig(config: GatewayConfig) {
        persistConfig(validateConfig(config), clearPendingEnrollment = true)
        recordDiagnostic("CONFIGURATION_SAVED")
    }

    private fun validateConfig(config: GatewayConfig): GatewayConfig {
        require(config.environmentId == BuildConfig.ENVIRONMENT_ID && !config.environmentConflict) {
            "Gateway credentials must belong to the current build environment"
        }
        require(config.deviceId.matches(Regex("[A-Za-z0-9._-]{3,80}"))) { "Invalid device identifier" }
        require(config.credentialKeyId.matches(Regex("[0-9a-f]{64}"))) { "A registered device key is required" }
        require(config.signingKeyAlias.isNotBlank()) { "The Android Keystore signing key is unavailable" }
        require(crypto.hasSigningKey(config.signingKeyAlias)) { "The Android Keystore signing key is unavailable" }
        require(config.paymentProvider.equals("TELEBIRR", ignoreCase = true)) {
            "The backend must assign the TELEBIRR provider"
        }
        require(config.receivingBankAccountId != null && config.receivingBankAccountId > 0) {
            "The backend must assign a receiving account"
        }
        require(config.assignmentVersion >= 0) { "Invalid receiving assignment version" }
        require(config.authorizedSubscriptionId == null || config.authorizedSubscriptionId >= 0) {
            "Invalid receiving subscription identifier"
        }
        val senders = config.allowedSenderIds.mapNotNull(::normalizeSender).toSet()
        require(senders.size == config.allowedSenderIds.size) { "Invalid provider sender identifier" }
        return config.copy(allowedSenderIds = senders, credentialRevoked = false)
    }

    fun applyServerAssignment(
        assignmentVersion: Int,
        paymentProvider: String,
        receivingBankAccountId: Long,
        receivingSubscriptionId: Long?,
        singleSimAuthorized: Boolean,
    ) {
        val current = config() ?: return
        require(assignmentVersion >= current.assignmentVersion) { "Stale receiving assignment response" }
        require(paymentProvider.equals("TELEBIRR", ignoreCase = true) && receivingBankAccountId > 0L) {
            "Invalid receiving assignment response"
        }
        require(receivingSubscriptionId == null || receivingSubscriptionId >= 0L) {
            "Invalid receiving subscription identifier"
        }
        persistConfig(current.copy(
            paymentProvider = paymentProvider,
            receivingBankAccountId = receivingBankAccountId,
            authorizedSubscriptionId = receivingSubscriptionId,
            singleSimAuthorized = singleSimAuthorized,
            assignmentVersion = assignmentVersion,
        ))
        recordDiagnostic("RECEIVING_ASSIGNMENT_REFRESHED")
    }

    fun applyServerProviderConfiguration(
        enabled: Boolean,
        authorizedSmsSenderIdentifiers: List<String>,
        currency: String,
        providerTimezone: String,
        supportedParserVersion: String,
        configurationVersion: Int,
    ) {
        val current = config() ?: return
        require(configurationVersion >= current.providerConfigurationVersion) {
            "Stale provider configuration response"
        }
        val senders = authorizedSmsSenderIdentifiers.mapNotNull(::normalizeSender).toSet()
        require(senders.size == authorizedSmsSenderIdentifiers.size
            && (!enabled || senders.isNotEmpty())) {
            "Invalid provider sender configuration"
        }
        require(currency == "ETB" && supportedParserVersion == TELEBIRR_PARSER_VERSION) {
            "Unsupported provider configuration"
        }
        require(runCatching { ZoneId.of(providerTimezone) }.isSuccess) {
            "Invalid provider timezone"
        }
        persistConfig(current.copy(
            providerEnabled = enabled,
            allowedSenderIds = senders,
            providerCurrency = currency,
            providerTimezone = providerTimezone,
            supportedParserVersion = supportedParserVersion,
            providerConfigurationVersion = configurationVersion,
        ))
        recordDiagnostic(if (enabled) "PROVIDER_CONFIGURATION_REFRESHED" else "PROVIDER_SMS_INGESTION_DISABLED")
    }

    /** Persist authenticated assignment and provider settings in one encrypted preference write. */
    fun applyServerSnapshot(
        assignmentVersion: Int,
        paymentProvider: String,
        receivingBankAccountId: Long,
        receivingSubscriptionId: Long?,
        singleSimAuthorized: Boolean,
        enabled: Boolean,
        authorizedSmsSenderIdentifiers: List<String>,
        currency: String,
        providerTimezone: String,
        selectedParserVersion: String,
        supportedParserVersions: List<String>,
        configurationVersion: Int,
    ) {
        val current = config() ?: return
        require(current.acceptsSnapshotVersions(assignmentVersion, configurationVersion)) {
            "Stale gateway configuration response"
        }
        require(paymentProvider.equals("TELEBIRR", ignoreCase = true) && receivingBankAccountId > 0L
            && (receivingSubscriptionId == null || receivingSubscriptionId >= 0L)) {
            "Invalid receiving assignment response"
        }
        val senders = authorizedSmsSenderIdentifiers.mapNotNull(::normalizeSender).toSet()
        val compatibleParsers = supportedParserVersions.toSet()
        require(senders.size == authorizedSmsSenderIdentifiers.size && (!enabled || senders.isNotEmpty())) {
            "Invalid provider sender configuration"
        }
        require(currency == "ETB" && selectedParserVersion == TELEBIRR_PARSER_VERSION
            && compatibleParsers.contains(TELEBIRR_PARSER_VERSION)) {
            recordDiagnostic("UNSUPPORTED_PARSER_VERSION")
            throw IllegalArgumentException("Unsupported gateway parser configuration")
        }
        require(providerTimezone == "Africa/Addis_Ababa") {
            recordDiagnostic("PROVIDER_TIMEZONE_UNSUPPORTED")
            throw IllegalArgumentException("Unsupported Telebirr provider timezone")
        }
        if (assignmentVersion == current.assignmentVersion && current.assignmentVersion > 0) {
            require(paymentProvider == current.paymentProvider
                && receivingBankAccountId == current.receivingBankAccountId
                && receivingSubscriptionId == current.authorizedSubscriptionId
                && singleSimAuthorized == current.singleSimAuthorized) {
                "Assignment changed without a new version"
            }
        }
        if (configurationVersion == current.providerConfigurationVersion && configurationVersion > 0) {
            require(enabled == current.providerEnabled && senders == current.allowedSenderIds
                && currency == current.providerCurrency && providerTimezone == current.providerTimezone
                && selectedParserVersion == current.supportedParserVersion) {
                "Provider settings changed without a new version"
            }
        }
        persistConfig(current.copy(
            paymentProvider = paymentProvider,
            receivingBankAccountId = receivingBankAccountId,
            authorizedSubscriptionId = receivingSubscriptionId,
            singleSimAuthorized = singleSimAuthorized,
            assignmentVersion = assignmentVersion,
            providerEnabled = enabled,
            allowedSenderIds = senders,
            providerCurrency = currency,
            providerTimezone = providerTimezone,
            supportedParserVersion = selectedParserVersion,
            supportedParserVersions = compatibleParsers,
            providerConfigurationVersion = configurationVersion,
        ))
        recordDiagnostic(if (enabled) "GATEWAY_CONFIGURATION_REFRESHED" else "PROVIDER_INGESTION_PAUSED")
    }

    fun markCredentialRevoked() {
        config()?.let { current ->
            current.signingKeyAlias.takeIf(String::isNotBlank)?.let(crypto::deleteSigningKey)
            persistConfig(current.copy(signingKeyAlias = "", credentialRevoked = true))
        }
        clearPendingRotation()
        clearPendingEnrollmentKey()
        recordDiagnostic("CREDENTIAL_REVOKED_BY_SERVER")
    }

    fun clearLocalCredentials() {
        config()?.signingKeyAlias?.takeIf(String::isNotBlank)?.let(crypto::deleteSigningKey)
        clearPendingRotation()
        clearPendingEnrollmentKey()
        clearPendingEnrollmentRequest()
        preferences.edit { remove(configKey) }
        recordDiagnostic("LOCAL_CREDENTIALS_CLEARED")
    }

    fun savePendingRotation(key: CryptoVault.SigningKey) {
        saveSigningKey(pendingRotationKey, key)
    }

    fun pendingRotation(): CryptoVault.SigningKey? = loadSigningKey(pendingRotationKey)

    fun clearPendingRotation(deleteKey: Boolean = true) {
        if (deleteKey) pendingRotation()?.let { crypto.deleteSigningKey(it.alias) }
        preferences.edit { remove(pendingRotationKey) }
    }

    fun savePendingEnrollmentKey(key: CryptoVault.SigningKey) {
        saveSigningKey(pendingEnrollmentKey, key)
    }

    fun pendingEnrollmentKey(): CryptoVault.SigningKey? = loadSigningKey(pendingEnrollmentKey)

    fun clearPendingEnrollmentKey(deleteKey: Boolean = true) {
        if (deleteKey) pendingEnrollmentKey()?.let { crypto.deleteSigningKey(it.alias) }
        check(preferences.edit().remove(pendingEnrollmentKey).commit()) {
            "PENDING_SIGNING_KEY_CLEAR_FAILED"
        }
    }

    @Synchronized
    fun savePendingEnrollmentRequest(request: PendingGatewayEnrollment) {
        require(request.invitationToken.matches(Regex("[A-Za-z0-9_-]{40,80}"))
            && request.displayName.isNotBlank() && request.displayName.length <= 120
            && request.applicationVersion.matches(Regex("[A-Za-z0-9._+-]{1,40}"))
            && request.signingKeyId.matches(Regex("[0-9a-f]{64}"))) {
            "Invalid pending gateway enrollment request"
        }
        val existing = pendingEnrollmentRequest()
        require(!hasPendingEnrollmentRequest() || existing == request) {
            "An interrupted enrollment must be recovered or resolved by an Admin before starting another"
        }
        val encrypted = Base64.getEncoder().encodeToString(crypto.encrypt(
            JSONObject()
                .put("invitationToken", request.invitationToken)
                .put("displayName", request.displayName)
                .put("applicationVersion", request.applicationVersion)
                .put("signingKeyId", request.signingKeyId)
                .toString()
                .toByteArray(Charsets.UTF_8),
        ))
        check(preferences.edit().putString(pendingEnrollmentRequestKey, encrypted).commit()) {
            "PENDING_ENROLLMENT_REQUEST_PERSIST_FAILED"
        }
    }

    @Synchronized
    fun pendingEnrollmentRequest(): PendingGatewayEnrollment? = runCatching {
        val encoded = preferences.getString(pendingEnrollmentRequestKey, null) ?: return null
        val json = JSONObject(String(crypto.decrypt(Base64.getDecoder().decode(encoded)), Charsets.UTF_8))
        PendingGatewayEnrollment(
            invitationToken = json.getString("invitationToken"),
            displayName = json.getString("displayName"),
            applicationVersion = json.getString("applicationVersion"),
            signingKeyId = json.getString("signingKeyId"),
        ).takeIf {
            it.invitationToken.matches(Regex("[A-Za-z0-9_-]{40,80}"))
                && it.displayName.isNotBlank() && it.displayName.length <= 120
                && it.applicationVersion.matches(Regex("[A-Za-z0-9._+-]{1,40}"))
                && it.signingKeyId.matches(Regex("[0-9a-f]{64}"))
        } ?: error("Pending enrollment record is invalid")
    }.onFailure { recordDiagnostic("PENDING_ENROLLMENT_UNAVAILABLE") }.getOrNull()

    fun hasPendingEnrollmentRequest(): Boolean = preferences.contains(pendingEnrollmentRequestKey)

    @Synchronized
    fun clearPendingEnrollmentRequest() {
        check(preferences.edit().remove(pendingEnrollmentRequestKey).commit()) {
            "PENDING_ENROLLMENT_REQUEST_CLEAR_FAILED"
        }
    }

    private fun saveSigningKey(storageKey: String, key: CryptoVault.SigningKey) {
        val json = JSONObject().put("keyId", key.keyId).put("alias", key.alias)
            .put("publicKey", key.publicKeyBase64).toString().toByteArray(Charsets.UTF_8)
        check(preferences.edit()
            .putString(storageKey, Base64.getEncoder().encodeToString(crypto.encrypt(json)))
            .commit()) {
            "PENDING_SIGNING_KEY_PERSIST_FAILED"
        }
    }

    private fun loadSigningKey(storageKey: String): CryptoVault.SigningKey? = runCatching {
        val encoded = preferences.getString(storageKey, null) ?: return null
        val json = JSONObject(String(crypto.decrypt(Base64.getDecoder().decode(encoded)), Charsets.UTF_8))
        CryptoVault.SigningKey(json.getString("keyId"), json.getString("alias"), json.getString("publicKey"))
            .takeIf { crypto.hasSigningKey(it.alias) }
    }.onFailure { recordDiagnostic("PENDING_KEY_UNAVAILABLE") }.getOrNull()

    fun recordDiagnostic(code: String) {
        if (code.matches(Regex("[A-Z0-9_]{1,64}"))) {
            preferences.edit { putString("last_safe_diagnostic", code) }
        }
    }

    fun lastDiagnostic(): String? = preferences.getString("last_safe_diagnostic", null)

    @Synchronized
    fun recordUnsupportedReversalMessage() {
        val count = preferences.getInt("unsupported_reversal_pending_count", 0)
        preferences.edit { putInt("unsupported_reversal_pending_count", (count + 1).coerceAtMost(100_000)) }
    }

    @Synchronized
    fun pendingUnsupportedReversalCount(): Int =
        preferences.getInt("unsupported_reversal_pending_count", 0)

    @Synchronized
    fun acknowledgeUnsupportedReversalCount(reported: Int) {
        val current = preferences.getInt("unsupported_reversal_pending_count", 0)
        preferences.edit { putInt("unsupported_reversal_pending_count", (current - reported).coerceAtLeast(0)) }
    }

    fun recordSuccessfulSync(atUtc: Long = System.currentTimeMillis()) {
        preferences.edit { putLong("last_successful_sync_utc", atUtc) }
    }

    fun lastSuccessfulSync(): Long? =
        preferences.getLong("last_successful_sync_utc", -1L).takeIf { it >= 0L }

    fun recordSuccessfulHeartbeat(atUtc: Long = System.currentTimeMillis()) {
        preferences.edit { putLong("last_successful_heartbeat_utc", atUtc) }
    }

    fun lastSuccessfulHeartbeat(): Long? =
        preferences.getLong("last_successful_heartbeat_utc", -1L).takeIf { it >= 0L }

    private fun persistConfig(config: GatewayConfig, clearPendingEnrollment: Boolean = false) {
        val senders = JSONArray().apply { config.allowedSenderIds.sorted().forEach { put(it) } }
        val json = JSONObject()
            .put("environmentId", config.environmentId)
            .put("backendOrigin", GatewayEnvironment.backendBaseUrl)
            .put("deviceId", config.deviceId)
            .put("credentialKeyId", config.credentialKeyId)
            .put("signingKeyAlias", config.signingKeyAlias)
            .put("allowedSenderIds", senders)
            .put("credentialRevoked", config.credentialRevoked)
            .put("paymentProvider", config.paymentProvider)
            .put("receivingBankAccountId", config.receivingBankAccountId)
            .put("authorizedSubscriptionId", config.authorizedSubscriptionId)
            .put("singleSimAuthorized", config.singleSimAuthorized)
            .put("assignmentVersion", config.assignmentVersion)
            .put("providerEnabled", config.providerEnabled)
            .put("providerCurrency", config.providerCurrency)
            .put("providerTimezone", config.providerTimezone)
            .put("supportedParserVersion", config.supportedParserVersion)
            .put("providerConfigurationVersion", config.providerConfigurationVersion)
            .put("supportedParserVersions", JSONArray().apply { config.supportedParserVersions.sorted().forEach { put(it) } })
            .toString()
            .toByteArray(Charsets.UTF_8)
        val editor = preferences.edit()
            .putString(configKey, Base64.getEncoder().encodeToString(crypto.encrypt(json)))
        if (clearPendingEnrollment) {
            editor.remove(pendingEnrollmentRequestKey)
            editor.remove(pendingEnrollmentKey)
        }
        check(editor.commit()) { "GATEWAY_CONFIGURATION_PERSIST_FAILED" }
    }

    companion object {
        fun hasValidatedInternet(context: Context): Boolean {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val network = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(network) ?: return false
            return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }

        const val TELEBIRR_PARSER_VERSION = "telebirr-incoming-template-v3"

        fun normalizeSender(sender: String?): String? =
            sender?.takeIf { it.matches(Regex("[A-Za-z0-9]{1,32}")) }
    }
}

val Context.gateway: AppContainer get() = (applicationContext as GatewayApplication).container
