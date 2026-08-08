package com.arrowsbot.controller

import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import com.arrowsbot.service.ArrowsAccessibilityService
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/**
 * Erkennt sprachunabhängig, ob:
 *  - ein Level abgeschlossen ist (kein Spielfeld mehr erkennbar / Herzen-UI verschwunden)
 *  - eine Werbung/ein Zwischenscreen aktiv ist (Fensterwechsel weg vom Spiel-Package)
 *  - ein "Weiter/Spielen"-Button erschienen ist (große, farblich abgesetzte,
 *    zentrierte Schaltfläche im unteren Drittel — Form-/Farb-Heuristik statt Text)
 *
 * OCR (ML Kit) wird optional als zusätzliches Signal genutzt, ist aber NICHT
 * Voraussetzung, damit die Erkennung auch bei ungewöhnlichen Sprachen/Fonts
 * funktioniert (Vorgabe: "Erkennung soll unabhängig von Sprache funktionieren").
 */
class LevelManager(private val gamePackageName: String) {

    enum class ScreenState { PLAYING, LEVEL_COMPLETE, AD_OR_INTERSTITIAL, UNKNOWN }

    private var lastKnownBoardSeenAt: Long = System.currentTimeMillis()
    private val boardMissingGraceMs = 1500L

    fun classify(screenshot: Bitmap, boardDetected: Boolean): ScreenState {
        val now = System.currentTimeMillis()

        // Signal 1: Fenster/Package-Wechsel weg vom Spiel (z. B. AdMob-WebView/Activity)
        val currentPkg = ArrowsAccessibilityService.lastWindowPackage
        if (currentPkg != null && currentPkg != gamePackageName &&
            now - ArrowsAccessibilityService.lastWindowChangeTimestamp < 3000
        ) {
            return ScreenState.AD_OR_INTERSTITIAL
        }

        // Signal 2: Spielfeld nicht mehr sichtbar -> vermutlich Zwischenbildschirm/Levelende
        if (boardDetected) {
            lastKnownBoardSeenAt = now
            return ScreenState.PLAYING
        }

        return if (now - lastKnownBoardSeenAt > boardMissingGraceMs) {
            ScreenState.LEVEL_COMPLETE
        } else {
            ScreenState.UNKNOWN // kurzer Flackerer/Übergang, noch nicht sicher genug
        }
    }

    /**
     * Sucht nach einer großen, prominent farbigen, annähernd rechteckigen
     * Schaltfläche im unteren Bilddrittel (typische Position von "Spielen"/
     * "Weiter"/"Play"-Buttons) — rein formbasiert, ohne Text zu lesen.
     */
    fun findLikelyPlayButton(screenshot: Bitmap): Point? {
        val mat = Mat()
        Utils.bitmapToMat(screenshot, mat)
        val hsv = Mat()
        Imgproc.cvtColor(mat, hsv, Imgproc.COLOR_RGB2HSV)

        // Gesättigte, "bunte" Bereiche (typisch für CTA-Buttons) isolieren
        val mask = Mat()
        org.opencv.core.Core.inRange(
            hsv,
            org.opencv.core.Scalar(0.0, 90.0, 90.0),
            org.opencv.core.Scalar(180.0, 255.0, 255.0),
            mask
        )

        val bottomThird = Rect(0, (screenshot.height * 0.66).toInt(), screenshot.width, screenshot.height)
        val roi = mask.submat(
            org.opencv.core.Rect(bottomThird.left, bottomThird.top, bottomThird.width(), bottomThird.height())
        )

        val contours = mutableListOf<org.opencv.core.MatOfPoint>()
        Imgproc.findContours(roi, contours, Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

        var best: org.opencv.core.Rect? = null
        var bestArea = 0
        for (c in contours) {
            val r = Imgproc.boundingRect(c)
            val area = r.width * r.height
            val aspect = r.width.toDouble() / maxOf(r.height, 1)
            // CTA-Buttons sind typischerweise breiter als hoch, mittig, groß
            if (aspect in 2.0..8.0 && area > screenshot.width * 40 && area > bestArea) {
                bestArea = area
                best = r
            }
        }

        mat.release(); hsv.release(); mask.release(); roi.release()
        contours.forEach { it.release() }

        return best?.let {
            Point(
                it.x + it.width / 2,
                bottomThird.top + it.y + it.height / 2
            )
        }
    }

    private fun maxOf(a: Int, b: Int) = if (a > b) a else b
}
