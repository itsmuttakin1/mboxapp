package com.mbox.app.player

import android.app.Activity
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.google.android.material.dialog.MaterialAlertDialogBuilder

@OptIn(UnstableApi::class)
object PlayerDialogsHelper {

    data class QualityChoice(
        val key: String,
        val label: String,
        val heightPx: Int = 0,
        val url: String? = null
    )

    fun showQualitySelector(
        activity: Activity,
        player: ExoPlayer,
        trackSelector: DefaultTrackSelector,
        separateQualityUrls: Map<String, String>,
        currentUrlKey: String,
        preferredQuality: String,
        onSavePreferred: (String) -> Unit,
        onSwitchUrl: (key: String, url: String) -> Unit
    ) {
        val validUrlQualities = separateQualityUrls
            .filterValues { it.isNotBlank() }
            .entries
            .sortedByDescending { parseQualityRank(it.key) }

        if (validUrlQualities.size > 1) {
            val choices = mutableListOf(QualityChoice("auto", "Auto (Best Available)"))
            validUrlQualities.forEach { (k, u) ->
                choices += QualityChoice(k, formatQualityLabel(k), parseQualityRank(k), u)
            }
            val labels = choices.map { it.label }.toTypedArray()
            val checked = choices.indexOfFirst { it.key.equals(currentUrlKey, ignoreCase = true) }.coerceAtLeast(0)

            MaterialAlertDialogBuilder(activity)
                .setTitle("Video Quality")
                .setSingleChoiceItems(labels, checked) { dialog, idx ->
                    val chosen = choices[idx]
                    onSavePreferred(chosen.key)
                    val targetUrl = chosen.url ?: validUrlQualities.first().value
                    onSwitchUrl(chosen.key, targetUrl)
                    dialog.dismiss()
                }
                .setNegativeButton("Close", null)
                .show()
            return
        }

        // Inspect adaptive HLS / DASH video tracks
        val videoHeights = extractAdaptiveHeights(player.currentTracks)
        if (videoHeights.size <= 1) {
            val singleLabel = videoHeights.firstOrNull()?.let { "${it}p (Single Quality)" }
                ?: "Original (Single Quality)"
            MaterialAlertDialogBuilder(activity)
                .setTitle("Video Quality")
                .setMessage("This stream provides only a single quality: $singleLabel.")
                .setPositiveButton("OK", null)
                .show()
            return
        }

        val choices = mutableListOf(QualityChoice("auto", "Auto (Adaptive)", 0))
        videoHeights.sortedDescending().forEach { h ->
            choices += QualityChoice("${h}p", formatQualityLabel("${h}p"), h)
        }
        val labels = choices.map { it.label }.toTypedArray()
        val checked = choices.indexOfFirst { it.key.equals(preferredQuality, ignoreCase = true) }.coerceAtLeast(0)

        MaterialAlertDialogBuilder(activity)
            .setTitle("Video Quality")
            .setSingleChoiceItems(labels, checked) { dialog, idx ->
                val chosen = choices[idx]
                onSavePreferred(chosen.key)
                val params = trackSelector.buildUponParameters()
                if (chosen.heightPx == 0) {
                    params.clearVideoSizeConstraints()
                } else {
                    params.setMaxVideoSize(Int.MAX_VALUE, chosen.heightPx)
                }
                trackSelector.setParameters(params)
                dialog.dismiss()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    fun showAudioTrackSelector(
        activity: Activity,
        player: ExoPlayer,
        trackSelector: DefaultTrackSelector,
        separateAudioUrls: Map<String, String> = emptyMap(),
        currentAudioLang: String = "",
        onSwitchAudioUrl: (String, String) -> Unit = { _, _ -> }
    ) {
        if (separateAudioUrls.isNotEmpty()) {
            val entries = separateAudioUrls.entries.toList()
            val labels = entries.map { it.key }.toTypedArray()
            val selIdx = entries.indexOfFirst { it.key.equals(currentAudioLang, ignoreCase = true) }.coerceAtLeast(0)
            MaterialAlertDialogBuilder(activity)
                .setTitle("Audio Language")
                .setSingleChoiceItems(labels, selIdx) { dialog, idx ->
                    val chosen = entries[idx]
                    onSwitchAudioUrl(chosen.key, chosen.value)
                    dialog.dismiss()
                }
                .setNegativeButton("Close", null)
                .show()
            return
        }

        val audioEntries = mutableListOf<Pair<String, TrackSelectionOverride?>>()
        val tracks = player.currentTracks
        var selectedIdx = 0

        tracks.groups.forEach { group ->
            if (group.type == C.TRACK_TYPE_AUDIO) {
                for (i in 0 until group.length) {
                    if (!group.isTrackSupported(i)) continue
                    val fmt = group.getTrackFormat(i)
                    val lang = fmt.language ?: "und"
                    val label = fmt.label ?: lang.uppercase()
                    val channels = if (fmt.channelCount > 0) " • ${fmt.channelCount}ch" else ""
                    val title = "$label ($lang)$channels"
                    if (group.isTrackSelected(i)) selectedIdx = audioEntries.size
                    audioEntries += title to TrackSelectionOverride(group.mediaTrackGroup, i)
                }
            }
        }

        if (audioEntries.isEmpty()) {
            Toast.makeText(activity, "No alternate audio tracks detected", Toast.LENGTH_SHORT).show()
            return
        }

        val labels = audioEntries.map { it.first }.toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle("Audio Track")
            .setSingleChoiceItems(labels, selectedIdx) { dialog, idx ->
                val override = audioEntries[idx].second ?: return@setSingleChoiceItems
                val params = trackSelector.buildUponParameters()
                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .addOverride(override)
                trackSelector.setParameters(params)
                dialog.dismiss()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    fun showSubtitleSelector(
        activity: Activity,
        player: ExoPlayer,
        trackSelector: DefaultTrackSelector,
        onToggleEnabled: (Boolean) -> Unit
    ) {
        val entries = mutableListOf<Pair<String, TrackSelectionOverride?>>()
        entries += "Subtitles Off" to null

        var selectedIdx = 0
        player.currentTracks.groups.forEach { group ->
            if (group.type == C.TRACK_TYPE_TEXT) {
                for (i in 0 until group.length) {
                    if (!group.isTrackSupported(i)) continue
                    val fmt = group.getTrackFormat(i)
                    val lang = fmt.language ?: "und"
                    val label = fmt.label ?: lang.uppercase()
                    if (group.isTrackSelected(i)) selectedIdx = entries.size
                    entries += "$label ($lang)" to TrackSelectionOverride(group.mediaTrackGroup, i)
                }
            }
        }

        if (entries.size == 1) {
            Toast.makeText(activity, "No subtitles available for this stream", Toast.LENGTH_SHORT).show()
            return
        }

        val labels = entries.map { it.first }.toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle("Subtitles")
            .setSingleChoiceItems(labels, selectedIdx) { dialog, idx ->
                val override = entries[idx].second
                val params = trackSelector.buildUponParameters()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                if (override == null) {
                    params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    onToggleEnabled(false)
                } else {
                    params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .addOverride(override)
                    onToggleEnabled(true)
                }
                trackSelector.setParameters(params)
                dialog.dismiss()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    fun showPlaybackInfo(activity: Activity, player: ExoPlayer, streamUrl: String) {
        val vFmt: Format? = player.videoFormat
        val aFmt: Format? = player.audioFormat
        val info = buildString {
            appendLine("Resolution: ${vFmt?.width ?: 0}x${vFmt?.height ?: 0}")
            appendLine("Video Codec: ${vFmt?.sampleMimeType ?: "N/A"} (${vFmt?.codecs ?: "-"})")
            appendLine("Frame Rate: ${if ((vFmt?.frameRate ?: -1f) > 0) "${vFmt?.frameRate} fps" else "Auto"}")
            appendLine("Video Bitrate: ${if ((vFmt?.bitrate ?: -1) > 0) "${(vFmt!!.bitrate / 1000)} kbps" else "Adaptive"}")
            appendLine("Audio Codec: ${aFmt?.sampleMimeType ?: "N/A"} (${aFmt?.language ?: "und"})")
            appendLine("Protocol / Source: ${streamUrl.substringBefore("://").uppercase()}")
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle("Playback Information")
            .setMessage(info)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun extractAdaptiveHeights(tracks: Tracks): List<Int> {
        val heights = linkedSetOf<Int>()
        tracks.groups.forEach { group ->
            if (group.type == C.TRACK_TYPE_VIDEO) {
                for (i in 0 until group.length) {
                    if (!group.isTrackSupported(i)) continue
                    val h = group.getTrackFormat(i).height
                    if (h > 0) heights += normalizeHeightBucket(h)
                }
            }
        }
        return heights.toList()
    }

    private fun normalizeHeightBucket(h: Int): Int = when {
        h >= 2000 -> 2160
        h >= 1000 -> 1080
        h >= 680 -> 720
        h >= 440 -> 480
        else -> 360
    }

    private fun parseQualityRank(key: String): Int = when {
        key.contains("2160") || key.contains("4k", true) -> 2160
        key.contains("1080") -> 1080
        key.contains("720") -> 720
        key.contains("480") -> 480
        key.contains("360") -> 360
        else -> 0
    }

    private fun formatQualityLabel(key: String): String = when {
        key.contains("2160") || key.contains("4k", true) -> "2160p / 4K Ultra HD"
        key.contains("1080") -> "1080p Full HD"
        key.contains("720") -> "720p HD"
        key.contains("480") -> "480p SD"
        key.contains("360") -> "360p Data Saver"
        else -> key
    }
}
