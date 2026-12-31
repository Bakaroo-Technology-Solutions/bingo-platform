package com.bakaroo.bingogateway

import java.net.URI
import java.util.Locale

/** Build-profile-owned backend configuration shared by every gateway API client. */
object GatewayEnvironment {
    val id: String = BuildConfig.ENVIRONMENT_ID
    val name: String = BuildConfig.ENVIRONMENT_NAME
    val backendBaseUrl: String = BuildConfig.BACKEND_BASE_URL.trimEnd('/')
    val backendHost: String = URI(backendBaseUrl).host
        ?: error("Gateway backend URL has no host")

    init {
        val uri = URI(backendBaseUrl)
        require(uri.userInfo == null && uri.query == null && uri.fragment == null) {
            "Gateway backend URL must be an origin without credentials or query parameters"
        }
        when (id) {
            "dev", "qa" -> {
                if (BuildConfig.ALLOW_CLEARTEXT_BACKEND) {
                    require(BuildConfig.DEBUG && uri.scheme == "http" && uri.host == LOCAL_EMULATOR_HOST
                        && uri.port in 1..65535 && (id != "qa" || uri.port == LOCAL_BACKEND_PORT)) {
                        "Cleartext is permitted only for an approved emulator debug backend"
                    }
                } else {
                    require(id == "qa" && backendBaseUrl == "https://api.test.bingo.bakaroo.com") {
                        "The remote QA backend must be the isolated HTTPS test origin"
                    }
                }
            }
            "prod" -> require(!BuildConfig.ALLOW_CLEARTEXT_BACKEND
                && backendBaseUrl == "https://api.bingo.bakaroo.com") {
                "The production gateway must use its HTTPS production origin"
            }
            else -> error("Unsupported gateway environment: $id")
        }
    }

    /**
     * Accept only configuration that belongs to this build. Older app versions stored
     * the backend URL but not a profile ID, so their URL is used once to classify them.
     */
    fun persistedConfigurationMatches(
        storedEnvironmentId: String?,
        legacyBackendUrl: String?,
        storedBackendOrigin: String? = null,
    ): Boolean {
        val hasEnvironmentId = !storedEnvironmentId.isNullOrBlank()
        val hasLegacyUrl = !legacyBackendUrl.isNullOrBlank()
        val hasStoredOrigin = !storedBackendOrigin.isNullOrBlank()
        if (!hasEnvironmentId && !hasLegacyUrl) return false
        if (hasEnvironmentId && storedEnvironmentId != id && canonicalEnvironmentId(storedEnvironmentId) != id) {
            return false
        }
        if (hasLegacyUrl && normalizeEndpoint(legacyBackendUrl) != normalizeEndpoint(backendBaseUrl)) {
            return false
        }
        if (hasStoredOrigin && normalizeEndpoint(storedBackendOrigin) != normalizeEndpoint(backendBaseUrl)) {
            return false
        }
        if (hasEnvironmentId && !hasLegacyUrl && !hasStoredOrigin) {
            return legacyProfileMatchesOrigin(storedEnvironmentId, backendBaseUrl)
        }
        return true
    }

    internal fun legacyProfileMatchesOrigin(storedEnvironmentId: String?, currentOrigin: String): Boolean {
        val originalOrigin = when (canonicalEnvironmentId(storedEnvironmentId)) {
            "dev" -> "http://10.0.2.2:8080"
            "qa" -> "https://api.test.bingo.bakaroo.com"
            "prod" -> "https://api.bingo.bakaroo.com"
            else -> return false
        }
        return normalizeEndpoint(originalOrigin) == normalizeEndpoint(currentOrigin)
    }

    private fun canonicalEnvironmentId(value: String?): String? = when (value) {
        "dev", "local", "development" -> "dev"
        "qa", "android-test", "test", "integration-test", "performance", "performance-test", "staging" -> "qa"
        "prod", "production" -> "prod"
        else -> null
    }

    private fun normalizeEndpoint(value: String?): String? = runCatching {
        val uri = URI(requireNotNull(value).trim())
        require(uri.isAbsolute && uri.host != null && uri.userInfo == null
            && uri.rawQuery == null && uri.rawFragment == null)
        val scheme = uri.scheme.lowercase(Locale.ROOT)
        val host = uri.host.lowercase(Locale.ROOT)
        val defaultPort = when (scheme) {
            "http" -> 80
            "https" -> 443
            else -> -1
        }
        val port = uri.port.takeIf { it >= 0 && it != defaultPort }
            ?.let { ":$it" }.orEmpty()
        val path = uri.rawPath.orEmpty().trimEnd('/')
        "$scheme://$host$port$path"
    }.getOrNull()

    const val LOCAL_EMULATOR_HOST = "10.0.2.2"
    const val LOCAL_BACKEND_PORT = 8080
}
