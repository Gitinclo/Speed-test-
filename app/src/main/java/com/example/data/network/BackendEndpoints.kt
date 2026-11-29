package com.example.data.network

import com.example.domain.math.SpeedMath
import com.example.domain.model.BackendMode
import com.example.domain.model.UserSettings

data class ResolvedEndpoints(
    val hostLabel: String,
    val metaUrl: String?,
    val pingUrl: String,
    val downloadUrl: String,
    val uploadUrl: String,
    val isCustom: Boolean
)

object BackendEndpoints {
    private const val CLOUDFLARE_HOST = "speed.cloudflare.com"
    private const val CLOUDFLARE_META = "https://speed.cloudflare.com/meta"
    private const val CLOUDFLARE_PING = "https://speed.cloudflare.com/__down?bytes=0"
    private const val CLOUDFLARE_DOWNLOAD = "https://speed.cloudflare.com/__down?bytes=25000000"
    private const val CLOUDFLARE_UPLOAD = "https://speed.cloudflare.com/__up"

    fun resolve(settings: UserSettings): ResolvedEndpoints {
        if (settings.backendMode == BackendMode.CUSTOM &&
            SpeedMath.isValidHttpUrl(settings.customBaseUrl)
        ) {
            val base = SpeedMath.normalizeBaseUrl(settings.customBaseUrl)
            return ResolvedEndpoints(
                hostLabel = SpeedMath.extractHost(base),
                metaUrl = CLOUDFLARE_META,
                pingUrl = "$base/ping",
                downloadUrl = "$base/download",
                uploadUrl = "$base/upload",
                isCustom = true
            )
        }
        return ResolvedEndpoints(
            hostLabel = CLOUDFLARE_HOST,
            metaUrl = CLOUDFLARE_META,
            pingUrl = CLOUDFLARE_PING,
            downloadUrl = CLOUDFLARE_DOWNLOAD,
            uploadUrl = CLOUDFLARE_UPLOAD,
            isCustom = false
        )
    }

    fun customPingUrl(rawBaseUrl: String): String? {
        if (!SpeedMath.isValidHttpUrl(rawBaseUrl)) return null
        return "${SpeedMath.normalizeBaseUrl(rawBaseUrl)}/ping"
    }
}
