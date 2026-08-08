package com.arrowsbot.solver

import android.graphics.Point
import android.graphics.Rect
import com.arrowsbot.vision.ArrowShape
import com.arrowsbot.vision.Direction

/**
 * Modelliert den aktuellen Zustand des Spielfelds als Grundlage für den Solver.
 *
 * Ein Pfeil kann entfernt werden, wenn sein Weg in Zeigerichtung bis zum
 * Spielfeldrand frei von anderen (noch vorhandenen) Pfeilen ist. Das ist die
 * zentrale Regel aus dem Lastenheft: "Jeder Pfeil kann nur entfernt werden,
 * wenn sein Weg frei ist."
 */
class GameState(
    val boardBounds: Rect,
    val arrows: List<ArrowShape>
) {

    /** Liefert alle Pfeile, die aktuell (im übergebenen removedIds-Zustand) entfernbar sind. */
    fun movableArrows(removedIds: Set<Int>): List<ArrowShape> {
        return arrows.filter { it.id !in removedIds && isPathClear(it, removedIds) }
    }

    /**
     * Prüft, ob der projizierte Weg des Pfeils in seine Richtung bis zum
     * Spielfeldrand von anderen, noch nicht entfernten Pfeilen frei ist.
     * Für CURVED-Pfeile wird stattdessen geprüft, ob entlang des erkannten
     * Pfad-Polygons keine andere Bounding-Box liegt.
     */
    private fun isPathClear(arrow: ArrowShape, removedIds: Set<Int>): Boolean {
        val others = arrows.filter { it.id != arrow.id && it.id !in removedIds }

        if (arrow.direction == Direction.CURVED) {
            // Grobe Näherung: prüfe jedes Liniensegment des erkannten Pfads
            // gegen die Bounding-Boxen anderer Pfeile.
            for (i in 0 until arrow.path.size - 1) {
                if (segmentIntersectsAny(arrow.path[i], arrow.path[i + 1], others)) return false
            }
            return true
        }

        val exitRect = projectToEdge(arrow)
        return others.none { rectsOverlap(exitRect, it.boundingBox) }
    }

    private fun projectToEdge(arrow: ArrowShape): Rect {
        val b = arrow.boundingBox
        return when (arrow.direction) {
            Direction.UP -> Rect(b.left, boardBounds.top, b.right, b.top)
            Direction.DOWN -> Rect(b.left, b.bottom, b.right, boardBounds.bottom)
            Direction.LEFT -> Rect(boardBounds.left, b.top, b.left, b.bottom)
            Direction.RIGHT -> Rect(b.right, b.top, boardBounds.right, b.bottom)
            else -> b
        }
    }

    private fun rectsOverlap(a: Rect, b: Rect): Boolean {
        return Rect.intersects(a, b)
    }

    private fun segmentIntersectsAny(p1: Point, p2: Point, others: List<ArrowShape>): Boolean {
        val segRect = Rect(
            minOf(p1.x, p2.x), minOf(p1.y, p2.y),
            maxOf(p1.x, p2.x), maxOf(p1.y, p2.y)
        )
        // Entartetes Rect (reine Linie) minimal aufblasen, damit intersects funktioniert
        if (segRect.width() == 0) segRect.inset(-2, 0)
        if (segRect.height() == 0) segRect.inset(0, -2)
        return others.any { Rect.intersects(segRect, it.boundingBox) }
    }
}
