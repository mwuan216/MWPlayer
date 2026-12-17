package com.tmplayer.browser

import androidx.compose.runtime.Immutable

@Immutable
data class BrowserBookmark(
    val id: String,
    val title: String,
    val url: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
data class BrowserHistoryEntry(
    val id: String,
    val title: String,
    val url: String,
    val visitedAt: Long = System.currentTimeMillis()
)

@Immutable
data class DetectedBrowserVideo(
    val url: String,
    val title: String = "",
    val pageUrl: String = "",
    val referer: String = "",
    val origin: String = "",
    val userAgent: String = "",
    val cookies: String = "",
    val mimeType: String = "",
    val qualityLabel: String = "",
    val thumbnailUrl: String = "",
    val sizeBytes: Long = 0L,
    val detectedAt: Long = System.currentTimeMillis(),
    val score: Int = 0
) {
    val isHls: Boolean
        get() = url.contains(".m3u8", ignoreCase = true) ||
            mimeType.contains("mpegurl", ignoreCase = true) ||
            mimeType.contains("m3u8", ignoreCase = true)

    val isDash: Boolean
        get() = url.contains(".mpd", ignoreCase = true) ||
            mimeType.contains("dash", ignoreCase = true)

    val formatBadge: String
        get() = when {
            isHls -> "HLS"
            isDash -> "DASH"
            url.contains(".mp4", ignoreCase = true) || mimeType.contains("mp4", ignoreCase = true) -> "MP4"
            url.contains(".webm", ignoreCase = true) || mimeType.contains("webm", ignoreCase = true) -> "WEBM"
            url.contains(".mkv", ignoreCase = true) || mimeType.contains("matroska", ignoreCase = true) -> "MKV"
            else -> "VIDEO"
        }
}

@Immutable
data class MarkedBrowserVideo(
    val id: String,
    val title: String,
    val videoUrl: String,
    val pageUrl: String = "",
    val referer: String = "",
    val origin: String = "",
    val userAgent: String = "",
    val cookies: String = "",
    val mimeType: String = "",
    val qualityLabel: String = "",
    val thumbnailUrl: String = "",
    val markedAt: Long = System.currentTimeMillis()
) {
    fun toDetectedVideo(): DetectedBrowserVideo = DetectedBrowserVideo(
        url = videoUrl,
        title = title,
        pageUrl = pageUrl,
        referer = referer,
        userAgent = userAgent,
        cookies = cookies,
        mimeType = mimeType,
        qualityLabel = qualityLabel,
        thumbnailUrl = thumbnailUrl,
        detectedAt = markedAt
    )
}

enum class BrowserDownloadStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Immutable
data class BrowserDownloadItem(
    val id: String,
    val title: String,
    val url: String,
    val referer: String = "",
    val filePath: String = "",
    val fileName: String = "",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val progressFraction: Float = 0f,
    val status: BrowserDownloadStatus = BrowserDownloadStatus.QUEUED,
    val errorMessage: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

enum class BrowserSearchEngine(val displayName: String, val searchUrlPrefix: String) {
    Google("Google", "https://www.google.com/search?q="),
    DuckDuckGo("DuckDuckGo", "https://duckduckgo.com/?q="),
    Bing("Bing", "https://www.bing.com/search?q="),
    YouTube("YouTube", "https://m.youtube.com/results?search_query=");

    companion object {
        fun fromString(raw: String?): BrowserSearchEngine =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: Google
    }
}

enum class BrowserStartupMode(val displayName: String) {
    LAST_PAGE("Mở lại trang cuối"),
    HOME("Trang chủ (Home)");

    companion object {
        fun fromString(raw: String?): BrowserStartupMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: LAST_PAGE
    }
}

@Immutable
data class BrowserShortcut(
    val title: String,
    val url: String,
    val iconEmoji: String,
    val id: String = url
)

@Immutable
data class AdBlockerEngine(
    val id: String,
    val name: String,
    val shortBadge: String,
    val badgeColorHex: Long,
    val description: String,
    val filterUrl: String,
    val fallbackUrl: String = "",
    val enabled: Boolean = true,
    val ruleCount: Int = 0,
    val lastUpdatedMs: Long = 0L,
    val isUpdating: Boolean = false
)

@Immutable
data class AdBlockDayStat(
    val dayKey: String,
    val label: String,
    val count: Long
)

@Immutable
data class BrowserTabInfo(
    val id: String,
    val title: String = "Trang mới",
    val url: String = "",
    val isIncognito: Boolean = false,
    val isDesktopMode: Boolean = false,
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val blockedAdsCount: Int = 0,
    val detectedVideos: List<DetectedBrowserVideo> = emptyList()
)
