package com.arrowsbot.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Point
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.CompletableDeferred

/**
 * Führt die eigentlichen Touch-Gesten aus (Accessibility-Gesten-API statt
 * Root/Instrumentation) und liefert grobe Signale zum Fensterzustand
 * (z. B. Wechsel zu einer Werbe-Activity/WebView), die der LevelManager
 * zusätzlich zur Bildanalyse auswerten kann.
 *
 * Sicherheitsregel aus dem Lastenheft: "maximal ein Tap pro Erkennungszyklus" —
 * wird hier über [tapInFlight] erzwungen, ein neuer Tap wird erst nach
 * Abschluss/Timeout des vorherigen zugelassen.
 */
class ArrowsAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "ArrowsBotAccessibility"
        @Volatile var instance: ArrowsAccessibilityService? = null

        /** Letztes Paket, in dem ein Fensterwechsel beobachtet wurde (Heuristik für Werbung/Zwischenscreens). */
        @Volatile var lastWindowPackage: String? = null
        @Volatile var lastWindowChangeTimestamp: Long = 0L
    }

    @Volatile private var tapInFlight = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.i(TAG, "Accessibility Service verbunden")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event?.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            lastWindowPackage = event.packageName?.toString()
            lastWindowChangeTimestamp = System.currentTimeMillis()
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "Accessibility Service unterbrochen")
    }

    /**
     * Tippt einmalig auf den angegebenen Punkt. Liefert true, wenn die Geste
     * erfolgreich ausgelöst (nicht zwingend "erfolgreich verarbeitet") wurde.
     * Blockiert weitere Taps, bis dieser abgeschlossen ist (Sicherheitsregel).
     */
    suspend fun tap(point: Point, durationMs: Long = 40L): Boolean {
        if (tapInFlight) {
            Log.w(TAG, "Tap ignoriert: vorheriger Tap noch aktiv")
            return false
        }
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
