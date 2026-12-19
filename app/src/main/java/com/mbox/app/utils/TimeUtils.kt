package com.mbox.app.utils

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

object TimeUtils {
    fun formatDateTime(timestampMs: Long): String {
        if (timestampMs <= 0L) return "Unknown"
        val sdf = SimpleDateFormat("MMM dd, yyyy • hh:mm a", Locale.getDefault())
        return sdf.format(Date(timestampMs))
    }

    fun formatDateShort(timestampMs: Long): String {
        if (timestampMs <= 0L) return "Recently"
        val sdf = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault())
        return sdf.format(Date(timestampMs))
    }

    fun formatRelative(timestampMs: Long): String {
        if (timestampMs <= 0L) return "Never"
        val diff = System.currentTimeMillis() - timestampMs
        if (diff < 60_000L) return "Just now"
        val mins = TimeUnit.MILLISECONDS.toMinutes(diff)
        if (mins < 60) return "${mins}m ago"
        val hours = TimeUnit.MILLISECONDS.toHours(diff)
        if (hours < 24) return "${hours}h ago"
        val days = TimeUnit.MILLISECONDS.toDays(diff)
        return if (days < 7) "${days}d ago" else formatDateShort(timestampMs)
    }

    fun formatDurationMs(ms: Long): String {
        if (ms <= 0L) return "00:00"
        val totalSeconds = ms / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}

object Constants {
    const val FCM_TOPIC_ALL = "mbox_all"
    const val EXTRA_CHANNEL_ID = "extra_channel_id"
    const val EXTRA_CHANNEL_LIST_IDS = "extra_channel_list_ids"
    const val EXTRA_MOVIE_ID = "extra_movie_id"
    const val EXTRA_MOVIE_LIST_IDS = "extra_movie_list_ids"
    const val EXTRA_ANIME_ID = "extra_anime_id"
    const val EXTRA_ANIME_EP_ID = "extra_anime_ep_id"
    const val EXTRA_STREAM_TITLE = "extra_stream_title"
    const val EXTRA_STREAM_URL = "extra_stream_url"
    const val EXTRA_STREAM_USER_AGENT = "extra_stream_ua"
    const val EXTRA_STREAM_REFERER = "extra_stream_referer"
    const val EXTRA_SUBTITLE_URL = "extra_subtitle_url"
    const val EXTRA_AUDIO_TRACK_NAMES = "extra_audio_track_names"
    const val EXTRA_AUDIO_TRACK_URLS = "extra_audio_track_urls"
    const val EXTRA_PLAYLIST_ID = "extra_playlist_id"
    const val EXTRA_FORCE_RESTART = "extra_force_restart"
    const val EXTRA_SMARTLINK_URL = "extra_smartlink_url"
    const val EXTRA_COUNTDOWN_SEC = "extra_countdown_sec"
    const val EXTRA_SKIP_ENABLED = "extra_skip_enabled"
    const val EXTRA_SEARCH_QUERY = "extra_search_query"
    const val OFFICIAL_SITE_URL = "https://itsmuttakinofficial.pages.dev"
    const val GITHUB_RELEASES_URL = "https://github.com/itsmuttakin1/mboxapp/releases"
}
