package com.example.data.network

import com.example.domain.math.SpeedMath
import com.example.domain.model.BackendMode
import com.example.domain.model.ServerRegion
import com.example.domain.model.UserSettings

data class ResolvedEndpoints(
    val hostLabel: String,
    val metaUrl: String?,
    val pingUrl: String,
    val downloadUrl: String,
    val uploadUrl: String,
    val isCustom: Boolean,
    val region: ServerRegion = ServerRegion.AUTO
)

object BackendEndpoints {
    private const val CLOUDFLARE_HOST = "speed.cloudflare.com"
    private const val CLOUDFLARE_META = "https://speed.cloudflare.com/meta"
    private const val CLOUDFLARE_PING = "https://speed.cloudflare.com/__down?bytes=0"
    private const val CLOUDFLARE_DOWNLOAD = "https://speed.cloudflare.com/__down?bytes=25000000"
    private const val CLOUDFLARE_UPLOAD = "https://speed.cloudflare.com/__up"

    fun resolve(settings: UserSettings): ResolvedEndpoints {
        val region = settings.serverRegion
        val regionSuffix = if (region == ServerRegion.AUTO) "" else " • ${region.code}"

        if (settings.backendMode == BackendMode.CUSTOM &&
            SpeedMath.isValidHttpUrl(settings.customBaseUrl)
        ) {
            val base = SpeedMath.normalizeBaseUrl(settings.customBaseUrl)
            val regionQuery = if (region == ServerRegion.AUTO) "" else "?region=${region.queryParam}"
            return ResolvedEndpoints(
                hostLabel = "${SpeedMath.extractHost(base)}$regionSuffix",
                metaUrl = CLOUDFLARE_META,
                pingUrl = "$base/ping$regionQuery",
                downloadUrl = "$base/download$regionQuery",
                uploadUrl = "$base/upload$regionQuery",
                isCustom = true,
                region = region
            )
        }

        val ampRegion = if (region == ServerRegion.AUTO) "" else "&region=${region.queryParam}"
        val qRegion = if (region == ServerRegion.AUTO) "" else "?region=${region.queryParam}"
        return ResolvedEndpoints(
            hostLabel = "$CLOUDFLARE_HOST$regionSuffix",
            metaUrl = CLOUDFLARE_META,
            pingUrl = "$CLOUDFLARE_PING$ampRegion",
            downloadUrl = "$CLOUDFLARE_DOWNLOAD$ampRegion",
            uploadUrl = "$CLOUDFLARE_UPLOAD$qRegion",
            isCustom = false,
            region = region
        )
    }

    fun customPingUrl(rawBaseUrl: String): String? {
        if (!SpeedMath.isValidHttpUrl(rawBaseUrl)) return null
        return "${SpeedMath.normalizeBaseUrl(rawBaseUrl)}/ping"
    }
}
