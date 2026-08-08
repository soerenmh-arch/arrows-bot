package com.arrowsbot.service

import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull

/**
 * Entkoppelt den ScreenCaptureService (Producer, läuft im Service-Prozess)
 * von der Analyse-Pipeline (Consumer, läuft in der BotEngine/ViewModel).
 * Nutzt StateFlow statt Channel, damit immer nur der aktuellste Frame
 * gehalten wird — alte, noch nicht verarbeitete Frames werden verworfen
 * (wir wollen keine Warteschlange von veralteten Screenshots).
 */
object ScreenFrameBus {
    private val _latestFrame = MutableStateFlow<Bitmap?>(null)
    val latestFrame: StateFlow<Bitmap?> = _latestFrame

    fun publish(bitmap: Bitmap) {
        val old = _latestFrame.value
        _latestFrame.value = bitmap
        old?.recycle()
    }

    fun framesNotNull() = latestFrame.filterNotNull()
}
