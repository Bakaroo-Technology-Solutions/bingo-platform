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
        if (id == LOCAL_ENVIRONMENT_ID) {
            require(BuildConfig.ALLOW_CLEARTEXT_BACKEND
                && uri.scheme.equals("http", ignoreCase = true)
                && uri.host == LOCAL_EMULATOR_HOST
                && uri.port == LOCAL_BACKEND_PORT) {
                "The local gateway profile must target the emulator host over the local backend port"
            }
        } else {
            require(!BuildConfig.ALLOW_CLEARTEXT_BACKEND
                && uri.scheme.equals("https", ignoreCase = true)) {
                "Remote gateway profiles require HTTPS"
            }
        }
    }

    /**
     * Accept only configuration that belongs to this build. Older app versions stored
     * the backend URL but not a profile ID, so their URL is used once to classify them.
     */
    fun persistedConfigurationMatches(
        storedEnvironmentId: String?,
        legacyBackendUrl: String?,
    ): Boolean {
        val hasEnvironmentId = !storedEnvironmentId.isNullOrBlank()
        val hasLegacyUrl = !legacyBackendUrl.isNullOrBlank()
        if (!hasEnvironmentId && !hasLegacyUrl) return false
        if (hasEnvironmentId && storedEnvironmentId != id) return false
        if (hasLegacyUrl && normalizeEndpoint(legacyBackendUrl) != normalizeEndpoint(backendBaseUrl)) {
            return false
        }
        return true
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

    const val LOCAL_ENVIRONMENT_ID = "local"
    const val LOCAL_EMULATOR_HOST = "10.0.2.2"
    const val LOCAL_BACKEND_PORT = 8080
}
