package com.arrowsbot.vision

import android.graphics.Bitmap
import android.graphics.Rect
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.min

/**
 * Grenzt den eigentlichen Spielbereich (das quadratische Pfeil-Gitter) vom
 * restlichen UI ab (Statusleiste, Herzen/Leben, Zurück-Button, untere Icons).
 *
 * Strategie: Das Spielfeld besteht aus dünnen dunklen Linien auf hellem
 * Hintergrund und bildet den größten zusammenhängenden Bereich mit hoher
 * Kantendichte in der Bildmitte. UI-Chrome oben/unten wird über feste
 * prozentuale Ausschluss-Bänder plus Konturflächen-Heuristik entfernt.
 *
 * KALIBRIERUNG (anhand eines echten Screenshots, 1080x2340, "Arrows – Puzzle
 * Escape"): Spielfeld liegt bei x 5,6%–94,3% der Breite, y 27,1%–72,8% der
 * Höhe; Seitenverhältnis ≈0,90 (fast quadratisch, leicht höher als breit
 * durch das Herz-/Statusband darüber). Linienfarbe dunkles Navy
 * RGB(17,20,51) auf reinweißem Hintergrund, Linienstärke ≈1% der Board-
 * breite. Diese Werte sind Startpunkte für genau dieses Gerät/diese
 * Auflösung — bei anderen Displaygrößen bleiben die PROZENTUALEN Bänder
 * stabil, absolute Pixelwerte nicht, daher wird hier ausschließlich relativ
 * zur Screenshot-Größe gerechnet.
 */
class GameBoardDetector {

    /**
     * @return Rect des Spielfelds in Bitmap-Koordinaten, oder null falls nicht sicher erkannt.
     */
    fun detectBoard(screenshot: Bitmap): Rect? {
        val mat = Mat()
        Utils.bitmapToMat(screenshot, mat)

        val gray = Mat()
        Imgproc.cvtColor(mat, gray, Imgproc.COLOR_RGBA2GRAY)

        // Kanten der dünnen Linienzeichnung hervorheben
        val edges = Mat()
        Imgproc.Canny(gray, edges, 50.0, 150.0)

        // Kanten leicht schließen, damit das Gitter zu einer zusammenhängenden
        // Kontur verschmilzt statt in viele kleine Fragmente zu zerfallen.
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, org.opencv.core.Size(9.0, 9.0))
        Imgproc.dilate(edges, edges, kernel)

        val contours = mutableListOf<MatOfPoint>()
        val hierarchy = Mat()
        Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

        // Ausschlussbänder, kalibriert am Referenz-Screenshot: das Board
        // beginnt erst bei ~27% der Höhe (darüber: Zurück/Reset-Icons,
        // Herzen, Fortschrittsbalken) und endet bei ~73% (darunter: freier
        // Raum + Debug/Menu-FAB-Button bei ~87-91%). 24%/80% lassen bewusst
        // Sicherheitsabstand nach beiden Seiten, damit kleine UI-Verschiebungen
        // auf anderen Geräten/Auflösungen nicht sofort das echte Board abschneiden.
        val topExclude = (screenshot.height * 0.24).toInt()
        val bottomExclude = (screenshot.height * 0.80).toInt()

        var best: Rect? = null
        var bestArea = 0

        for (c in contours) {
            val r = Imgproc.boundingRect(c)
            if (r.y < topExclude && r.y + r.height < topExclude) continue
            if (r.y > bottomExclude) continue
            val area = r.width * r.height
            // Referenzwert: Board-Seitenverhältnis ≈0,90 und ≈88,6% der
            // Bildschirmbreite. Toleranzband 0,65–1,3 bzw. min. 65% Breite
            // deckt moderate Abweichungen durch andere Displayformate ab,
            // ohne z. B. eine einzelne breite Werbebanner-Kontur fälschlich
            // als Board zu erkennen.
            val aspect = r.width.toDouble() / max(r.height, 1)
            if (aspect in 0.65..1.3 && r.width > screenshot.width * 0.65 && area > bestArea) {
                bestArea = area
                best = Rect(r.x, r.y, r.x + r.width, r.y + r.height)
            }
        }

        mat.release(); gray.release(); edges.release(); hierarchy.release()
        contours.forEach { it.release() }

        return best?.let { clampToBitmap(it, screenshot) }
    }

    private fun clampToBitmap(r: Rect, bmp: Bitmap): Rect {
        val left = max(0, r.left)
        val top = max(0, r.top)
        val right = min(bmp.width, r.right)
        val bottom = min(bmp.height, r.bottom)
        return Rect(left, top, right, bottom)
    }
}
