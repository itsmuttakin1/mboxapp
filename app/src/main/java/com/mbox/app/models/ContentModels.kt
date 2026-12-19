package com.mbox.app.models

import com.google.firebase.database.IgnoreExtraProperties

@IgnoreExtraProperties
data class AppConfig(
    val name: String = "M BOX",
    val version: String = "1.0.0",
    val latestVersion: String = "1.0.0",
    val latestVersionCode: Int = 1,
    val updateUrl: String = "",
    val updateMessage: String = "",
    val forceUpdate: Boolean = false,
    val optionalUpdate: Boolean = true,
    val maintenanceMode: Boolean = false,
    val maintenanceMessage: String = "M BOX is undergoing scheduled maintenance. Please check back shortly.",
    val logoUrl: String = ""
)

@IgnoreExtraProperties
data class AdsConfig(
    val enabled: Boolean = false,
    val provider: String = "adsterra",
    val smartLinkUrl: String = "",
    val countdownSeconds: Int = 10,
    val showOnAppLaunch: Boolean = true,
    val skipEnabled: Boolean = true
)

@IgnoreExtraProperties
data class PlayerConfig(
    val watermarkEnabled: Boolean = true,
    val watermarkText: String = "M BOX",
    val watermarkPosition: String = "top_right",
    val watermarkOpacity: Float = 0.65f,
    val defaultQuality: String = "auto",
    val autoQuality: Boolean = true,
    val maxRetryCount: Int = 3,
    val connectTimeoutMs: Int = 15000
)

@IgnoreExtraProperties
data class Category(
    val id: String = "",
    val name: String = "",
    val type: String = "all", // live, movie, all
    val order: Int = 0,
    val enabled: Boolean = true
)

@IgnoreExtraProperties
data class Channel(
    val id: String = "",
    val name: String = "",
    val categoryId: String = "",
    val categoryName: String = "",
    val logoUrl: String = "",
    val streamUrl: String = "",
    val description: String = "",
    val userAgent: String = "",
    val referer: String = "",
    val defaultAudioLanguage: String = "",
    val qualityUrls: Map<String, String> = emptyMap(),
    val order: Int = 0,
    val featured: Boolean = false,
    val isNew: Boolean = false,
    val position: String = "normal",
    val enabled: Boolean = true,
    val createdAt: Long = 0L,
    val streamType: String = "",
    val speedMs: Long = 0L
) {
    fun hasMultipleQualityUrls(): Boolean = qualityUrls.values.count { it.isNotBlank() } > 1
}

@IgnoreExtraProperties
data class Movie(
    val id: String = "",
    val title: String = "",
    val description: String = "",
    val genre: String = "",
    val categoryId: String = "",
    val releaseYear: Int = 2026,
    val duration: String = "",
    val durationMinutes: Int = 0,
    val posterUrl: String = "",
    val bannerUrl: String = "",
    val videoUrl: String = "",
    val qualityUrls: Map<String, String> = emptyMap(),
    val audioTracks: Map<String, String> = emptyMap(),
    val subtitleUrl: String = "",
    val audioLanguage: String = "",
    val userAgent: String = "",
    val referer: String = "",
    val featured: Boolean = false,
    val popular: Boolean = false,
    val rating: String = "",
    val language: String = "",
    val enabled: Boolean = true,
    val createdAt: Long = 0L
) {
    fun hasMultipleQualityUrls(): Boolean = qualityUrls.values.count { it.isNotBlank() } > 1
}

@IgnoreExtraProperties
data class PlaylistItem(
    val id: String = "",
    val title: String = "",
    val streamUrl: String = "",
    val logoUrl: String = "",
    val group: String = "",
    val type: String = "live", // live or movie
    val userAgent: String = "",
    val referer: String = "",
    val order: Int = 0
)

@IgnoreExtraProperties
data class Playlist(
    val id: String = "",
    val name: String = "",
    val imageUrl: String = "",
    val description: String = "",
    val sourceUrl: String = "",
    val enabled: Boolean = true,
    val isLocal: Boolean = false,
    val createdAt: Long = 0L,
    val items: Map<String, PlaylistItem> = emptyMap()
) {
    fun orderedItems(): List<PlaylistItem> = items.values.sortedBy { it.order }
}

@IgnoreExtraProperties
data class Notice(
    val id: String = "",
    val title: String = "",
    val description: String = "",
    val imageUrl: String = "",
    val important: Boolean = false,
    val enabled: Boolean = true,
    val createdAt: Long = 0L
)

@IgnoreExtraProperties
data class Banner(
    val id: String = "",
    val title: String = "",
    val subtitle: String = "",
    val imageUrl: String = "",
    val actionType: String = "none", // movie, channel, url, notice, none
    val actionTarget: String = "",
    val order: Int = 0,
    val enabled: Boolean = true
)

@IgnoreExtraProperties
data class AnimeEpisode(
    val id: String = "",
    val seasonNumber: Int = 1,
    val episodeNumber: Int = 1,
    val title: String = "",
    val videoUrl: String = "",
    val subtitleUrl: String = "",
    val audioTracks: Map<String, String> = emptyMap(),
    val createdAt: Long = 0L
)

@IgnoreExtraProperties
data class AnimeSeries(
    val id: String = "",
    val title: String = "",
    val description: String = "",
    val genre: String = "Anime",
    val releaseYear: Int = 2026,
    val posterUrl: String = "",
    val bannerUrl: String = "",
    val featured: Boolean = true,
    val enabled: Boolean = true,
    val createdAt: Long = 0L,
    val episodes: Map<String, AnimeEpisode> = emptyMap()
) {
    fun orderedEpisodes(): List<AnimeEpisode> =
        episodes.values.sortedWith(compareBy<AnimeEpisode> { it.seasonNumber }.thenBy { it.episodeNumber })
}
