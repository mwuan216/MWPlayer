package com.tmplayer.shortdrama

import androidx.compose.runtime.Immutable

/** Các nguồn Phim Ngắn AI & ShortDrama hỗ trợ */
enum class ShortDramaSource(
    val displayName: String,
    val badge: String,
    val shortDesc: String
) {
    PhimNganOnline(
        displayName = "PhimNgắn AI",
        badge = "AI Online",
        shortDesc = "Kho Phim AI & Ngắn Việt/Trung Vietsub + Thuyết Minh nhiều tập"
    ),
    PhimNganNet(
        displayName = "Kho AI 1200+",
        badge = "Ngắn Net",
        shortDesc = "Hơn 1.200+ Phim AI & Đoản Kịch Vietsub từ PhimNganAPI & Net"
    ),
    PhimAiOnline(
        displayName = "PhimAI.online",
        badge = "PhimAI YT",
        shortDesc = "Hơn 10.000+ Phim AI Hot nhất từ YouTube, gom sẵn theo thể loại"
    );

    companion object {
        fun fromString(value: String?): ShortDramaSource {
            return entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) } ?: PhimNganOnline
        }
    }
}

@Immutable
data class ShortDramaFilterOption(
    val slug: String,
    val label: String
)

@Immutable
data class ShortDramaItem(
    val id: String,
    val title: String,
    val originTitle: String = "",
    val slug: String,
    val posterUrl: String = "",
    val year: String = "",
    val episodeLabel: String = "",
    val totalEpisodes: Int = 1,
    val audioLabel: String = "Vietsub",
    val category: String = "",
    val tags: List<String> = emptyList(),
    val description: String = "",
    val isAi: Boolean = false,
    val source: ShortDramaSource = ShortDramaSource.PhimNganOnline,
    val scoreOrViews: String = "",
    val seriesId: String = ""
)

@Immutable
data class ShortDramaEpisode(
    val id: String,
    val number: Int,
    val title: String,
    val slug: String = "",
    val audio: String = "vietsub",
    val sourceUrl: String = "",
    val posterUrl: String = ""
)

@Immutable
data class ShortDramaDetail(
    val item: ShortDramaItem,
    val description: String = "",
    val episodes: List<ShortDramaEpisode> = emptyList(),
    val related: List<ShortDramaItem> = emptyList()
)

@Immutable
data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

@Immutable
data class ShortDramaStreamCandidate(
    val videoUrl: String,
    val audioUrl: String = "",
    val label: String = "",
    val height: Int = 0
)

@Immutable
data class ShortDramaQualityOption(
    val label: String,
    val height: Int,
    val videoUrl: String,
    val audioUrl: String = "",
    val isMuxed: Boolean = false
)

@Immutable
data class ShortDramaStream(
    val streamUrl: String,
    val referer: String,
    val title: String,
    val episodeTitle: String,
    val subtitleUrl: String = "",
    val cues: List<SubtitleCue> = emptyList(),
    val isPortrait: Boolean = true,
    val audioLabel: String = "Vietsub",
    val youtubeVideoId: String = "",
    val useEmbedPlayer: Boolean = false,
    val userAgent: String = "",
    val audioStreamUrl: String = "",
    val fallbackStreams: List<ShortDramaStreamCandidate> = emptyList(),
    val qualityOptions: List<ShortDramaQualityOption> = emptyList(),
    val selectedQualityLabel: String = ""
)

@Immutable
data class ShortDramaProgress(
    val key: String,
    val item: ShortDramaItem,
    val episodeNumber: Int,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
)
