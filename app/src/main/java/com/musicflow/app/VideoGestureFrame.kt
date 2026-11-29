package com.musicflow.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.Window
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.abs
import kotlin.math.roundToInt

internal interface VideoGestureLevels {
    fun read(control: VideoEdgeControl): Float
    fun write(control: VideoEdgeControl, level: Float): Float
    fun release()
}

private class WindowVideoGestureLevels(context: Context, private val window: Window?) : VideoGestureLevels {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val originalBrightness = window?.attributes?.screenBrightness
    private var brightnessChanged = false
    private val resolver = context.contentResolver
    override fun read(control: VideoEdgeControl): Float = when (control) {
        VideoEdgeControl.BRIGHTNESS -> window?.attributes?.screenBrightness
            ?.takeIf { it >= 0f } ?: (Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f)
                .coerceIn(.02f, 1f)
        VideoEdgeControl.VOLUME -> {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
        }
    }

    override fun write(control: VideoEdgeControl, level: Float): Float {
        when (control) {
            VideoEdgeControl.BRIGHTNESS -> window?.let {
                it.attributes = it.attributes.apply { screenBrightness = level.coerceIn(.02f, 1f) }
                brightnessChanged = true
            }
            VideoEdgeControl.VOLUME -> {
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val target = (level * max).roundToInt().coerceIn(0, max)
                if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) != target)
                    runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
            }
        }
        return read(control)
    }

    override fun release() {
        if (brightnessChanged && originalBrightness != null)
            window?.let { it.attributes = it.attributes.apply { screenBrightness = originalBrightness } }
        brightnessChanged = false
    }
}

@Composable
internal fun videoGestureWindow(): Window? {
    val view = LocalView.current
    (view.parent as? DialogWindowProvider)?.window?.let { return it }
    var context = view.context
    while (context is ContextWrapper) {
        if (context is Activity) return context.window
        val base = context.baseContext
        if (base === context) break
        context = base
    }
    return (context as? Activity)?.window
}

/** Native parent intercepts only vertical edge drags after touch slop.
 * Normal taps, horizontal seek gestures and central player controls remain with PlayerView. */
internal class VideoGestureFrame(context: Context, private val levels: VideoGestureLevels) : FrameLayout(context) {
    constructor(context: Context, window: Window?) : this(context, WindowVideoGestureLevels(context, window))
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var candidate: VideoEdgeControl? = null
    private var active: VideoEdgeControl? = null
    private var startX = 0f
    private var startY = 0f
    private var initial = 0f
    private val indicator = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 16f
        gravity = Gravity.CENTER
        setPadding(20, 12, 20, 12)
        background = GradientDrawable().apply {
            setColor(0xCC111111.toInt())
            cornerRadius = 12f * resources.displayMetrics.density
        }
        visibility = GONE
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        elevation = 8f * resources.displayMetrics.density
    }
    private val hide = Runnable { indicator.visibility = GONE }

    init {
        addView(indicator, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    fun install(content: android.view.View) {
        addView(content, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun begin(event: MotionEvent) {
        active = null
        startX = event.x
        startY = event.y
        candidate = VideoGesturePolicy.edge(startX, startY, width, height)
    }

    private fun activate(event: MotionEvent): Boolean {
        val control = candidate ?: return false
        val dx = event.x - startX
        val dy = event.y - startY
        if (abs(dx) > slop && abs(dx) >= abs(dy)) { candidate = null; return false }
        if (!VideoGesturePolicy.vertical(dx, dy, slop)) return false
        active = control
        initial = levels.read(control)
        parent?.requestDisallowInterceptTouchEvent(true)
        update(event)
        return true
    }

    private fun update(event: MotionEvent) {
        val control = active ?: return
        val value = VideoGesturePolicy.level(initial, startY, event.y, height,
            if (control == VideoEdgeControl.BRIGHTNESS) .02f else 0f)
        val actual = levels.write(control, value)
        indicator.text = (if (control == VideoEdgeControl.BRIGHTNESS) "Яркость " else "Громкость ") +
            (actual * 100f).roundToInt() + "%"
        indicator.layoutParams = (indicator.layoutParams as LayoutParams).apply {
            gravity = Gravity.CENTER_VERTICAL or if (control == VideoEdgeControl.BRIGHTNESS) Gravity.LEFT else Gravity.RIGHT
            val margin = (20 * resources.displayMetrics.density).toInt()
            leftMargin = margin
            rightMargin = margin
        }
        removeCallbacks(hide)
        indicator.visibility = VISIBLE
    }

    private fun end() {
        if (active != null) { removeCallbacks(hide); postDelayed(hide, 800L) }
        active = null
        candidate = null
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> { begin(event); false }
        MotionEvent.ACTION_MOVE -> active != null || activate(event)
        MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { end(); false }
        else -> false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean = when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> { begin(event); true }
        MotionEvent.ACTION_MOVE -> { if (active != null) update(event) else activate(event); true }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> { end(); true }
        else -> true
    }

    fun releaseGestures() {
        end()
        removeCallbacks(hide)
        levels.release()
    }
}
