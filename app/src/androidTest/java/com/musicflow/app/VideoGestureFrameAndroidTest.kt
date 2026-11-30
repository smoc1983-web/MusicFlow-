package com.musicflow.app

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VideoGestureFrameAndroidTest {
    @Test fun realTouchDispatchRoutesVerticalEdgesWithoutHijackingCenterOrHorizontal() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val values = mutableMapOf(VideoEdgeControl.BRIGHTNESS to .5f, VideoEdgeControl.VOLUME to .5f)
            val writes = mutableListOf<VideoEdgeControl>()
            val levels = object : VideoGestureLevels {
                override fun read(control: VideoEdgeControl): Float = values.getValue(control)
                override fun write(control: VideoEdgeControl, level: Float): Float {
                    writes.add(control)
                    values[control] = level
                    return level
                }
                override fun release() {}
            }
            val frame = VideoGestureFrame(context, levels)
            frame.install(View(context).apply { isClickable = true })
            frame.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
            frame.layout(0, 0, 1000, 800)
            fun drag(x: Float, y: Float, endX: Float, endY: Float) {
                val down = SystemClock.uptimeMillis()
                fun send(action: Int, xx: Float, yy: Float, offset: Long) {
                    MotionEvent.obtain(down, down + offset, action, xx, yy, 0).also {
                        try { frame.dispatchTouchEvent(it) } finally { it.recycle() }
                    }
                }
                send(MotionEvent.ACTION_DOWN, x, y, 0)
                send(MotionEvent.ACTION_MOVE, (x + endX) / 2, (y + endY) / 2, 100)
                send(MotionEvent.ACTION_MOVE, endX, endY, 200)
                send(MotionEvent.ACTION_UP, endX, endY, 250)
            }
            try {
                drag(100f, 400f, 100f, 200f)
                assertTrue(values.getValue(VideoEdgeControl.BRIGHTNESS) > .5f)
                assertEquals(.5f, values.getValue(VideoEdgeControl.VOLUME), .001f)
                drag(900f, 400f, 900f, 600f)
                assertTrue(values.getValue(VideoEdgeControl.VOLUME) < .5f)
                val count = writes.size
                drag(500f, 400f, 500f, 200f)
                drag(100f, 400f, 400f, 410f)
                assertEquals(count, writes.size)
            } finally { frame.releaseGestures() }
        }
    }
}
