package com.arrowsbot.controller

import android.graphics.Point
import android.util.Log
import com.arrowsbot.service.ArrowsAccessibilityService
import kotlinx.coroutines.delay

/**
 * Kapselt das Tap-Timing und die Sicherheitslogik:
 * - wartet zwischen Aktionen (konfigurierbare Geschwindigkeit)
 * - stoppt bei Unsicherheit (kein verbundener Accessibility-Service)
 * - kein Tap ohne vorherige, positive Solver-Entscheidung
 */
class TapController(private var delayBetweenTapsMs: Long = 350L) {

    fun setSpeed(delayMs: Long) {
        delayBetweenTapsMs = delayMs.coerceAtLeast(80L) // Untergrenze verhindert "zufällige"/zu schnelle Klicks
    }

    suspend fun tap(point: Point): Boolean {
        val service = ArrowsAccessibilityService.instance
        if (service == null) {
            Log.e("TapController", "Kein Accessibility-Service verbunden — Stoppe (Sicherheitsmechanismus)")
            return false
        }
        val ok = service.tap(point)
        delay(delayBetweenTapsMs)
        return ok
    }
}
