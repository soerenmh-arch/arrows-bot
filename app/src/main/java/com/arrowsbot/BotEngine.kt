package com.arrowsbot

import android.content.Context
import android.graphics.Point
import android.graphics.Rect
import com.arrowsbot.controller.LevelManager
import com.arrowsbot.controller.TapController
import com.arrowsbot.data.LearningRepository
import com.arrowsbot.service.ScreenFrameBus
import com.arrowsbot.solver.GameSolver
import com.arrowsbot.solver.GameState
import com.arrowsbot.vision.ArrowDetector
import com.arrowsbot.vision.GameBoardDetector
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class BotStatus(
    val running: Boolean = false,
    val levelsSolved: Int = 0,
    val errors: Int = 0,
    val lastMessage: String = "Bereit",
    val currentArrowCount: Int = 0
)

/**
 * Zentrale Steuerungsschleife (State Machine), siehe Architekturübersicht
 * im README. Läuft in einem eigenen Coroutine-Scope, unabhängig vom UI.
 *
 * Ablauf pro Zyklus:
 *  1. Neuesten Screenshot vom ScreenFrameBus holen.
 *  2. Spielfeld erkennen (GameBoardDetector).
 *  3. Falls kein Spielfeld: LevelManager klassifiziert Screen
 *     (Werbung / Levelende / unklar) und reagiert entsprechend.
 *  4. Falls Spielfeld vorhanden: Pfeile erkennen (ArrowDetector),
 *     GameState bauen, Solver fragen, welche Pfeile JETZT sicher
 *     entfernbar sind, EINEN davon antippen (max. 1 Tap/Zyklus).
 *  5. Kurze Pause (Geschwindigkeits-Einstellung), dann von vorn.
 */
class BotEngine(
    context: Context,
    private val gamePackageName: String = "com.lessmore.arrows" // ggf. anpassen an tatsächliche Paket-ID
) {
    private val boardDetector = GameBoardDetector()
    private val arrowDetector = ArrowDetector()
    private val solver = GameSolver()
    private val tapController = TapController()
    private val levelManager = LevelManager(gamePackageName)
    private val learningRepo = LearningRepository(context)

    private val _status = MutableStateFlow(BotStatus())
    val status: StateFlow<BotStatus> = _status

    private var job: Job? = null
    private var currentLevelRemovedIds = mutableSetOf<Int>()
    private var currentLevelArrowTotal = 0
    private var currentLevelStartTime = 0L
    private var currentLevelTaps = 0

    fun start(scope: CoroutineScope, cycleDelayMs: Long = 400L) {
        if (job?.isActive == true) return
        _status.value = _status.value.copy(running = true, lastMessage = "Gestartet")
        job = scope.launch(Dispatchers.Default) {
            while (isActive) {
                try {
                    runCycle()
                } catch (e: Exception) {
                    learningRepo.recordError()
                    _status.value = _status.value.copy(
                        errors = learningRepo.getErrorCount(),
                        lastMessage = "Fehler im Zyklus: ${e.message} — stoppe zur Sicherheit"
                    )
                    stop()
                    break
                }
                delay(cycleDelayMs)
            }
        }
    }

    fun stop() {
        job?.cancel()
        _status.value = _status.value.copy(running = false, lastMessage = "Gestoppt")
    }

    fun setSpeed(delayMs: Long) = tapController.setSpeed(delayMs)

    private suspend fun runCycle() {
        val frame = ScreenFrameBus.latestFrame.value ?: run {
            _status.value = _status.value.copy(lastMessage = "Warte auf ersten Screenshot…")
            return
        }

        val boardRect = boardDetector.detectBoard(frame)
        val state = levelManager.classify(frame, boardDetected = boardRect != null)

        when (state) {
            LevelManager.ScreenState.AD_OR_INTERSTITIAL -> {
                _status.value = _status.value.copy(lastMessage = "Werbung erkannt — warte…")
                // Bewusst KEIN automatisches Wegklicken von Werbung ohne klares
                // "Spielen"-Signal, um Fehlklicks/ungewollte Käufe zu vermeiden.
                return
            }

            LevelManager.ScreenState.LEVEL_COMPLETE -> {
                if (currentLevelArrowTotal > 0) {
                    learningRepo.recordLevelSolved(
                        arrowCount = currentLevelArrowTotal,
                        tapsUsed = currentLevelTaps,
                        durationMs = System.currentTimeMillis() - currentLevelStartTime
                    )
                }
                val playButton = levelManager.findLikelyPlayButton(frame)
                if (playButton != null) {
                    tapController.tap(playButton)
                    _status.value = _status.value.copy(
                        lastMessage = "Level abgeschlossen — starte nächstes Level",
                        levelsSolved = learningRepo.getSolvedCount()
                    )
                } else {
                    _status.value = _status.value.copy(lastMessage = "Levelende erkannt, kein Button gefunden — warte")
                }
                resetLevelTracking()
                return
            }

            LevelManager.ScreenState.UNKNOWN -> {
                _status.value = _status.value.copy(lastMessage = "Übergang erkannt — warte auf stabilen Zustand")
                return
            }

            LevelManager.ScreenState.PLAYING -> Unit // weiter unten behandelt
        }

        val board = boardRect ?: return
        val boardBitmap = android.graphics.Bitmap.createBitmap(
            frame, board.left, board.top, board.width(), board.height()
        )
        val detection = arrowDetector.detect(boardBitmap, Point(board.left, board.top))

        if (currentLevelArrowTotal == 0) {
            currentLevelArrowTotal = detection.arrows.size
            currentLevelStartTime = System.currentTimeMillis()
            currentLevelRemovedIds.clear()
        }

        val gameState = GameState(board, detection.arrows)
        val safeMoves = solver.nextSafeMoves(gameState, currentLevelRemovedIds)

        _status.value = _status.value.copy(
            currentArrowCount = detection.arrows.size - currentLevelRemovedIds.size,
            lastMessage = "Erkenne ${detection.arrows.size} Pfeile, ${safeMoves.size} sicher entfernbar"
        )

        if (safeMoves.isEmpty()) {
            if (detection.arrows.isNotEmpty()) {
                learningRepo.recordDetectionIssue(
                    "Keine sicheren Züge trotz ${detection.arrows.size} erkannten Pfeilen — evtl. Fehlerkennung"
                )
            }
            return // Sicherheitsmechanismus: bei Unsicherheit stoppen/warten, nicht raten
        }

        // Bevorzuge den Zug, der laut Solver-Heuristik am meisten weitere Züge freischaltet.
        val chosen = safeMoves.first()
        val tapped = tapController.tap(chosen.tapPoint)
        if (tapped) {
            currentLevelRemovedIds.add(chosen.id)
            currentLevelTaps++
        }
    }

    private fun resetLevelTracking() {
        currentLevelArrowTotal = 0
        currentLevelTaps = 0
        currentLevelRemovedIds.clear()
    }
}
