package com.mbox.app.player

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

class PlayerGestureHelper(
    private val activity: Activity,
    private val container: View,
    private val allowSeekGestures: Boolean,
    private val isLocked: () -> Boolean,
    private val onSingleTap: () -> Unit,
    private val onSeekDelta: (Long) -> Unit,
    private val onHudUpdate: (label: String, percent: Int, isBrightness: Boolean) -> Unit,
    private val onGestureEnd: () -> Unit,
    private val onHorizontalSeekPreview: ((deltaMs: Long) -> Unit)? = null,
    private val onHorizontalSeekCommit: ((deltaMs: Long) -> Unit)? = null,
    private val onHoldSpeedStart: (() -> Unit)? = null,
    private val onHoldSpeedEnd: (() -> Unit)? = null
) : View.OnTouchListener {

    private val audioManager = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    private var startX = 0f
    private var startY = 0f
    private var startBrightness = 0.5f
    private var startVolume = 0
    private var gestureMode: Int = 0 // 0=none, 1=brightness, 2=volume, 3=horizontal_seek
    private var pendingSeekDeltaMs: Long = 0L
    private var isHoldingSpeed: Boolean = false

    private val detector = GestureDetector(
        activity,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                onSingleTap()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isLocked() || !allowSeekGestures) return false
                val isRight = e.x > container.width / 2f
                onSeekDelta(if (isRight) 10_000L else -10_000L)
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (isLocked() || !allowSeekGestures || gestureMode != 0) return
                isHoldingSpeed = true
                onHoldSpeedStart?.invoke()
            }
        }
    )

    override fun onTouch(v: View, event: MotionEvent): Boolean {
        detector.onTouchEvent(event)
        if (isLocked()) return true

        val edgeGuardPx = 48 * activity.resources.displayMetrics.density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                gestureMode = 0
                pendingSeekDeltaMs = 0L
                val lp = activity.window.attributes
                startBrightness = if (lp.screenBrightness >= 0f) lp.screenBrightness else 0.5f
                startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            }
            MotionEvent.ACTION_MOVE -> {
                if (isHoldingSpeed) return true
                // Avoid interfering with Android system edge/nav gestures
                if (startY < edgeGuardPx || startY > container.height - edgeGuardPx) return true
                val dx = event.x - startX
                val dy = startY - event.y

                if (gestureMode == 0) {
                    if (allowSeekGestures && abs(dx) > 30 && abs(dx) > abs(dy) * 1.25f) {
                        gestureMode = 3
                    } else if (abs(dy) > 24 && abs(dy) > abs(dx)) {
                        gestureMode = if (event.x < container.width / 2f) 1 else 2
                    }
                }

                when (gestureMode) {
                    1 -> {
                        val delta = dy / (container.height * 0.65f)
                        val nextB = (startBrightness + delta).coerceIn(0.05f, 1.0f)
                        val lp = activity.window.attributes
                        lp.screenBrightness = nextB
                        activity.window.attributes = lp
                        onHudUpdate("Brightness", (nextB * 100).toInt(), true)
                    }
                    2 -> {
                        val deltaSteps = ((dy / (container.height * 0.65f)) * maxVolume).toInt()
                        val nextV = (startVolume + deltaSteps).coerceIn(0, maxVolume)
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextV, 0)
                        onHudUpdate("Volume", ((nextV * 100f) / maxVolume).toInt(), false)
                    }
                    3 -> {
                        val width = container.width.coerceAtLeast(1).toFloat()
                        // Full-width swipe = +/- 90 seconds
                        pendingSeekDeltaMs = ((dx / width) * 90_000L).toLong()
                        onHorizontalSeekPreview?.invoke(pendingSeekDeltaMs)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isHoldingSpeed) {
                    isHoldingSpeed = false
                    onHoldSpeedEnd?.invoke()
                }
                if (gestureMode == 3) {
                    val delta = pendingSeekDeltaMs
                    gestureMode = 0
                    pendingSeekDeltaMs = 0L
                    onGestureEnd()
                    if (abs(delta) >= 1000L) {
                        onHorizontalSeekCommit?.invoke(delta)
                    }
                } else if (gestureMode != 0) {
                    gestureMode = 0
                    onGestureEnd()
                }
            }
        }
        return true
    }
}
