package com.arrowsbot.vision

import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Erkennt einzelne Pfeile innerhalb des Spielfeld-Ausschnitts.
 *
 * Ansatz (bewusst NICHT reines Bild-Matching, wie im Lastenheft gefordert):
 *   1. Kantenbild + Konturerkennung trennt jeden Pfeil als eigene Kontur,
 *      da Pfeile im Spiel als separate, nicht überlappende Linienzüge mit
 *      Lücken dazwischen gezeichnet sind (bzw. sich an Kreuzungen berühren,
 *      was über Konturgröße/-form gefiltert wird).
 *   2. Für jede Kontur wird die Pfad-Polylinie approximiert
 *      (Douglas-Peucker via approxPolyDP) -> ergibt Wegpunkte für gerade
 *      UND gebogene Pfeile.
 *   3. Die Pfeilspitze wird über die lokale "Breite" entlang der Kontur
 *      gefunden: am Pfeilkopf ist die Kontur durch die Spitze+Widerhaken
 *      lokal breiter/komplexer als am schlanken Schaft.
 *   4. Aus den letzten beiden Wegpunkten vor der Spitze wird der
 *      Austrittsvektor (Richtung, in die der Pfeil "zeigt") berechnet.
 *
 * KALIBRIERUNG (Referenz-Screenshot 1080x2340, "Arrows – Puzzle Escape"):
 *   - Linien sind dunkles Navy RGB(17,20,51) auf reinweißem Hintergrund,
 *     Linienstärke ≈11px bei 957px Board-Breite (≈1,15% der Boardbreite).
 *   - Das Board zerfällt in genau 20 unzusammenhängende Objekte je Level:
 *     5 lange gewundene S/L-Pfade (Konturfläche grob 20.000–38.000 in dieser
 *     Auflösung) und 15 kürzere/gerade Pfeile (Konturfläche grob 1.200–8.500).
 *     Kein Bildrauschen unterhalb dieser Werte gefunden — die Trennung
 *     zwischen "echtes Objekt" und "Rauschen" ist also klar, ABER die
 *     absoluten Pixelwerte gelten nur für diese Auflösung.
 *   - Deshalb: minContourArea wird per Default relativ zur Board-Fläche
 *     berechnet (siehe [DEFAULT_MIN_AREA_FRACTION]) statt als fixe Zahl —
 *     das bleibt über verschiedene Displaygrößen/DPI hinweg gültig, ein
 *     hartkodierter Pixelwert wäre es nicht.
 */
class ArrowDetector {

    companion object {
        /**
         * Kleinstes im Referenz-Screenshot gefundenes echtes Objekt hatte
         * ca. 0,12% der Board-Fläche (1189px von 1.022.913px Board-Fläche).
         * 0,05% liegt bewusst darunter als Sicherheitsmarge (fängt auch
         * kleinere Pfeile auf höher aufgelösten/kleineren Boards ab),
         * bleibt aber weit über echtem Kompressions-/Kamera-Rauschen.
         */
        const val DEFAULT_MIN_AREA_FRACTION = 0.0005
    }

    data class DetectionResult(val arrows: List<ArrowShape>, val debugMat: Mat? = null)

    fun detect(boardBitmap: Bitmap, boardOffset: Point, minContourArea: Double? = null): DetectionResult {
        val effectiveMinArea = minContourArea
            ?: (boardBitmap.width.toDouble() * boardBitmap.height.toDouble() * DEFAULT_MIN_AREA_FRACTION)

        val src = Mat()
        Utils.bitmapToMat(boardBitmap, src)

        val gray = Mat()
        Imgproc.cvtColor(src, gray, Imgproc.COLOR_RGBA2GRAY)

        // Adaptive Threshold statt fixem Schwellwert: robust gegenüber
        // unterschiedlicher Beleuchtung/Theme (Hell-/Dunkelmodus des Spiels).
        // Referenzbild bestätigt reinweißen Hintergrund + einheitlich dunkle
        // Linie (RGB 17,20,51) — ein fixer Grauwert-Schwellwert von z. B.
        // <100 würde auf DIESEM Screenshot ebenfalls zuverlässig funktionieren,
        // adaptiveThreshold bleibt aber die robustere Wahl für andere
        // Themes/Level-Hintergründe.
        val bin = Mat()
        Imgproc.adaptiveThreshold(
            gray, bin, 255.0,
            Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY_INV, 15, 5.0
        )

        val contours = mutableListOf<MatOfPoint>()
        val hierarchy = Mat()
        Imgproc.findContours(bin, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)

        val arrows = mutableListOf<ArrowShape>()
        var nextId = 0

        for (c in contours) {
            val area = Imgproc.contourArea(c)
            if (area < effectiveMinArea) continue // Rauschen

            val rect = Imgproc.boundingRect(c)
            // Sehr breite/hohe Konturen sind meist der Spielfeldrahmen selbst -> überspringen
            if (rect.width > boardBitmap.width * 0.9 && rect.height > boardBitmap.height * 0.9) continue

            val poly = MatOfPoint2f()
            val c2f = MatOfPoint2f(*c.toArray())
            val epsilon = 0.01 * Imgproc.arcLength(c2f, true)
            Imgproc.approxPolyDP(c2f, poly, epsilon, true)
            val points = poly.toArray()
            if (points.size < 3) continue

            val path = simplifyToPath(points)
            val (tipIndex, direction) = findArrowhead(path)
            if (path.isEmpty()) continue

            val tap = Point(rect.x + rect.width / 2 + boardOffset.x, rect.y + rect.height / 2 + boardOffset.y)
            val offsetPath = path.map { Point(it.x + boardOffset.x, it.y + boardOffset.y) }
            val offsetRect = Rect(
                rect.x + boardOffset.x, rect.y + boardOffset.y,
                rect.x + rect.width + boardOffset.x, rect.y + rect.height + boardOffset.y
            )

            arrows.add(
                ArrowShape(
                    id = nextId++,
                    boundingBox = offsetRect,
                    path = offsetPath,
                    direction = direction,
                    tapPoint = tap
                )
            )

            c2f.release(); poly.release()
        }

        src.release(); gray.release(); bin.release(); hierarchy.release()
        contours.forEach { it.release() }

        return DetectionResult(arrows)
    }

    /** Reduziert approxPolyDP-Punkte auf eine geordnete Pfad-Sequenz (einfacher Polygonzug). */
    private fun simplifyToPath(points: Array<org.opencv.core.Point>): List<Point> {
        return points.map { Point(it.x.toInt(), it.y.toInt()) }
    }

    /**
     * Sucht den Punkt mit der größten lokalen "Winkeländerung/Breite" als
     * Pfeilspitzen-Kandidat und leitet daraus die Zeigerichtung ab.
     * Fällt bei einfachen 2-Punkt-Pfaden auf reine Vektor-Richtung zurück.
     */
    private fun findArrowhead(path: List<Point>): Pair<Int, Direction> {
        if (path.size < 2) return -1 to Direction.UNKNOWN

        if (path.size == 2) {
            return 1 to vectorToDirection(path[1].x - path[0].x, path[1].y - path[0].y)
        }

        // Punkt mit stärkstem lokalen Knick = wahrscheinlichste Pfeilspitze
        var maxAngleDelta = -1.0
        var tipIdx = path.size / 2
        for (i in 1 until path.size - 1) {
            val v1x = path[i].x - path[i - 1].x
            val v1y = path[i].y - path[i - 1].y
            val v2x = path[i + 1].x - path[i].x
            val v2y = path[i + 1].y - path[i].y
            val a1 = atan2(v1y.toDouble(), v1x.toDouble())
            val a2 = atan2(v2y.toDouble(), v2x.toDouble())
            var delta = abs(a1 - a2)
            if (delta > Math.PI) delta = 2 * Math.PI - delta
            if (delta > maxAngleDelta) {
                maxAngleDelta = delta
                tipIdx = i
            }
        }

        val isCurved = maxAngleDelta > Math.PI / 6 // >30° Knick => keine Gerade
        val last = path.last()
        val prev = path[path.size - 2]
        val dir = if (isCurved) Direction.CURVED else vectorToDirection(last.x - prev.x, last.y - prev.y)
        return tipIdx to dir
    }

    private fun vectorToDirection(dx: Int, dy: Int): Direction {
        return if (abs(dx) > abs(dy)) {
            if (dx > 0) Direction.RIGHT else Direction.LEFT
        } else {
            if (dy > 0) Direction.DOWN else Direction.UP
        }
    }
}
