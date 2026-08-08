package com.arrowsbot.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Point
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import kotlinx.coroutines.CompletableDeferred

class ArrowsAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "ArrowsBotAccessibility"
        @Volatile var instance: ArrowsAccessibilityService? = null
        @Volatile var lastWindowPackage: String? = null
        @Volatile var lastWindowChangeTimestamp: Long = 0L
    }

    @Volatile private var tapInFlight = false

    override fun onServiceConnected() {
        try {
            super.onServiceConnected()
            instance = this
            Log.i(TAG, "Accessibility Service verbunden")
            Toast.makeText(this, "Arrows Bot Dienst gestartet OK", Toast.LENGTH_LONG).show()
        } catch (e: Throwable) {
            Toast.makeText(this, "FEHLER onServiceConnected: ${e}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        try {
            if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event?.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            ) {
                lastWindowPackage = event.packageName?.toString()
                lastWindowChangeTimestamp = System.currentTimeMillis()
            }
        } catch (e: Throwable) {
            Toast.makeText(this, "FEHLER onAccessibilityEvent: ${e}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "Accessibility Service unterbrochen")
    }

    suspend fun tap(point: Point, durationMs: Long = 40L): Boolean {
        if (tapInFlight) return false
        tapInFlight = true
        val result = CompletableDeferred<Boolean>()
        val path = Path().apply { moveTo(point.x.toFloat(), point.y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                tapInFlight = false
                result.complete(true)
            }
            override fun onCancelled(gestureDescription: GestureDescription?) {
                tapInFlight = false
                result.complete(false)
            }
        }, null)
        if (!dispatched) {
            tapInFlight = false
            return false
        }
        return result.await()
    }
}
