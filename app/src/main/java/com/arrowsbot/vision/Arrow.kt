package com.arrowsbot.vision

import android.graphics.Point
import android.graphics.Rect

/**
 * Mögliche Pfeilrichtungen. "CURVED" markiert Pfeile, deren Pfad nicht
 * geradlinig ist (L-Form, S-Form etc.) — der Solver behandelt diese über
 * den vollständigen Pfad (waypoints), nicht nur über eine einzelne Richtung.
 */
enum class Direction { UP, DOWN, LEFT, RIGHT, CURVED, UNKNOWN }

/**
 * Repräsentiert einen erkannten Pfeil auf dem Spielfeld.
 *
 * @param id            Eindeutige ID (Reihenfolge der Erkennung), dient als Knoten-ID im Solver-Graph.
 * @param boundingBox   Umschließendes Rechteck in Bildschirm-/Bitmap-Koordinaten.
 * @param path          Liste der Wegpunkte entlang der Pfeil-Linie, vom Start (Spitze/Ende) zur
 *                       Austrittsrichtung. Bei geraden Pfeilen nur 2 Punkte, bei gebogenen mehr.
 * @param direction      Grobe Austrittsrichtung (für die Kollisionsprüfung an der Spielfeldkante).
 * @param tapPoint       Punkt, auf den getippt werden muss, um den Pfeil zu entfernen
 *                       (meist der Mittelpunkt der boundingBox).
 * @param occludedBy     IDs anderer Pfeile, die diesen Pfeil aktuell (teilweise) verdecken —
 *                       wird vom BoardModel befüllt, nicht vom Detector selbst.
 */
data class ArrowShape(
    val id: Int,
    val boundingBox: Rect,
    val path: List<Point>,
    val direction: Direction,
    val tapPoint: Point,
    var occludedBy: MutableSet<Int> = mutableSetOf(),
    var removed: Boolean = false
)
