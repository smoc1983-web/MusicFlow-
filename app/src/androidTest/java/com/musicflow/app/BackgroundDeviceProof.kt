package com.musicflow.app

import android.app.Instrumentation
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.test.uiautomator.UiDevice

/** Verify the actual state transition, not UiAutomator's best-effort HOME acknowledgement. */
internal fun moveActivityToBackground(activity: MainActivity, instrumentation: Instrumentation,
    device: UiDevice) {
    val result = device.executeShellCommand(
        "am start -W -a android.intent.action.MAIN -c android.intent.category.HOME")
    val deadline = SystemClock.elapsedRealtime() + 15000L
    while (SystemClock.elapsedRealtime() < deadline) {
        var stopped = false
        instrumentation.runOnMainSync {
            stopped = !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        if (stopped) return
        SystemClock.sleep(200L)
    }
    throw AssertionError("HOME did not stop MusicFlow Activity: " + result.take(400))
}

internal fun verifyDisplayOff(context: Context) {
    val power = context.getSystemService(PowerManager::class.java)
    val deadline = SystemClock.elapsedRealtime() + 5000L
    while (SystemClock.elapsedRealtime() < deadline) {
        if (!power.isInteractive) return
        SystemClock.sleep(100L)
    }
    throw AssertionError("Emulator display did not turn off")
}
