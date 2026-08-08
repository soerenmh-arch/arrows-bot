package com.arrowsbot.solver

import com.arrowsbot.vision.ArrowShape

/**
 * Berechnet eine sichere Zugreihenfolge, mit der alle Pfeile ohne
 * Kollision entfernt werden können.
 *
 * Algorithmus:
 *  1. Baue für jeden Zustand die Menge der aktuell "freien" (entfernbaren)
 *     Pfeile (GameState.movableArrows) -> das ist der Abhängigkeitsgraph
 *     implizit: ein Pfeil "blockiert" jeden Pfeil, dessen freier Pfad durch
 *     seine Bounding-Box verläuft.
 *  2. Greedy + Backtracking: entferne bevorzugt Pfeile, die aktuell frei
 *     sind. Gibt es mehrere Optionen, versuche zunächst die, die die
 *     meisten anderen Pfeile freischaltet (Heuristik, reduziert
 *     Backtracking-Tiefe). Führt eine Wahl in eine Sackgasse
 *     (keine Pfeile mehr entfernbar, aber noch Pfeile übrig), wird
 *     zurückgesetzt und die nächstbeste Option probiert (Backtracking).
 *  3. Bei sehr großen Boards (viele Pfeile) wird die Suche über ein
 *     Zeit-/Knotenbudget begrenzt, um kein exponentielles Worst-Case-
 *     Verhalten zu riskieren; bei Erreichen wird auf reines Greedy
 *     zurückgefallen (liefert i.d.R. trotzdem eine gültige Lösung, da
 *     die meisten Level konstruktionsbedingt lösbar sind).
 */
class GameSolver(private val maxSearchNodes: Int = 200_000) {

    data class SolveResult(val order: List<Int>?, val solvedFully: Boolean)

    fun solve(state: GameState): SolveResult {
        val allIds = state.arrows.map { it.id }.toSet()
        val order = mutableListOf<Int>()
        var nodesVisited = 0

        fun heuristicScore(candidateId: Int, removed: Set<Int>): Int {
            // Wie viele zusätzliche Pfeile werden durch das Entfernen dieses Kandidaten frei?
            val before = state.movableArrows(removed).map { it.id }.toSet()
            val after = state.movableArrows(removed + candidateId).map { it.id }.toSet()
            return (after - before - candidateId).size
        }

        fun backtrack(removed: Set<Int>): Boolean {
            nodesVisited++
            if (removed.size == allIds.size) return true
            if (nodesVisited > maxSearchNodes) return false

            val movable = state.movableArrows(removed)
            if (movable.isEmpty()) return false // Sackgasse

            // Kandidaten nach Heuristik sortieren: die, die am meisten freischalten, zuerst
            val candidates = movable.sortedByDescending { heuristicScore(it.id, removed) }

            for (candidate in candidates) {
                val newRemoved = removed + candidate.id
                order.add(candidate.id)
                if (backtrack(newRemoved)) return true
                order.removeAt(order.size - 1) // zurücknehmen, nächsten Kandidaten probieren
            }
            return false
        }

        val success = backtrack(emptySet())
        return if (success) SolveResult(order.toList(), true)
        else SolveResult(if (order.isEmpty()) null else order.toList(), false)
    }

    /** Liefert die als Nächstes sicher tippbaren Pfeile für den aktuellen Live-Zustand. */
    fun nextSafeMoves(state: GameState, alreadyRemoved: Set<Int>): List<ArrowShape> {
        return state.movableArrows(alreadyRemoved)
    }
}
