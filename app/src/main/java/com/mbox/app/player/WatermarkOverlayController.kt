package com.mbox.app.player

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.ui.PlayerView
import com.mbox.app.models.PlayerConfig

object WatermarkOverlayController {

    fun apply(
        watermarkView: TextView,
        config: PlayerConfig,
        playerView: PlayerView? = null,
        videoSize: VideoSize? = null
    ) {
        if (!config.watermarkEnabled) {
            watermarkView.visibility = View.GONE
            return
        }
        watermarkView.visibility = View.VISIBLE
        watermarkView.text = config.watermarkText.ifBlank { "M BOX" }
        watermarkView.alpha = config.watermarkOpacity.coerceIn(0.1f, 1.0f)

        val lp = watermarkView.layoutParams as? FrameLayout.LayoutParams ?: return
        lp.gravity = when (config.watermarkPosition.lowercase()) {
            "top_left" -> Gravity.TOP or Gravity.START
            "bottom_left" -> Gravity.BOTTOM or Gravity.START
            "bottom_right" -> Gravity.BOTTOM or Gravity.END
            else -> Gravity.TOP or Gravity.END
        }

        val density = watermarkView.resources.displayMetrics.density
        val baseSide = (14 * density).toInt()
        val baseTopBottom = (14 * density).toInt()

        var extraHoriz = 0
        var extraVert = 0
        if (playerView != null && videoSize != null &&
            playerView.width > 0 && playerView.height > 0 &&
            videoSize.width > 0 && videoSize.height > 0
        ) {
            val viewW = playerView.width.toFloat()
            val viewH = playerView.height.toFloat()
            val videoAspect = (videoSize.width * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
            val viewAspect = viewW / viewH
            if (viewAspect > videoAspect) {
                // Pillarboxed (black bars on left & right)
                val renderedW = viewH * videoAspect
                extraHoriz = ((viewW - renderedW) / 2f).toInt().coerceAtLeast(0)
            } else {
                // Letterboxed (black bars on top & bottom)
                val renderedH = viewW / videoAspect
                extraVert = ((viewH - renderedH) / 2f).toInt().coerceAtLeast(0)
            }
        }

        lp.setMargins(
            baseSide + extraHoriz,
            baseTopBottom + extraVert,
            baseSide + extraHoriz,
            baseTopBottom + extraVert
        )
        watermarkView.layoutParams = lp
    }

    fun bindToPlayer(
        watermarkView: TextView,
        playerView: PlayerView,
        player: Player,
        configProvider: () -> PlayerConfig
    ) {
        var latestSize: VideoSize = player.videoSize
        fun refresh() {
            apply(watermarkView, configProvider(), playerView, latestSize)
        }
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                latestSize = videoSize
                refresh()
            }
        })
        playerView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            refresh()
        }
        refresh()
    }
}
