package com.arrowsbot.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Speichert Statistiken über gelöste Level, Fehler und Erkennungsprobleme,
 * damit die App über Sitzungen hinweg "lernt" (z. B. welche Solver-Heuristik
 * bei welcher Pfeilanzahl am schnellsten zu einer Lösung führt).
 *
 * Bewusst einfach gehalten (SharedPreferences + JSON) statt einer vollen DB,
 * da die gespeicherte Datenmenge klein/aggregiert bleibt (Zähler + kurze Logs).
 * Für ein echtes ML-Lernsystem (z. B. Nachjustieren der CV-Schwellwerte)
 * ist dies die Stelle, an der Trainingsdaten gesammelt würden.
 */
class LearningRepository(context: Context) {

    private val prefs = context.getSharedPreferences("arrows_bot_learning", Context.MODE_PRIVATE)

    fun recordLevelSolved(arrowCount: Int, tapsUsed: Int, durationMs: Long) {
        val history = getHistoryArray()
        val entry = JSONObject().apply {
            put("arrowCount", arrowCount)
            put("tapsUsed", tapsUsed)
            put("durationMs", durationMs)
            put("timestamp", System.currentTimeMillis())
        }
        history.put(entry)
        prefs.edit().putString(KEY_HISTORY, history.toString())
            .putInt(KEY_SOLVED_COUNT, getSolvedCount() + 1)
            .apply()
    }

    fun recordDetectionIssue(description: String) {
        val issues = getIssuesArray()
        issues.put(JSONObject().apply {
            put("description", description)
            put("timestamp", System.currentTimeMillis())
        })
        prefs.edit().putString(KEY_ISSUES, issues.toString()).apply()
    }

    fun recordError() {
        prefs.edit().putInt(KEY_ERROR_COUNT, getErrorCount() + 1).apply()
    }

    fun getSolvedCount(): Int = prefs.getInt(KEY_SOLVED_COUNT, 0)
    fun getErrorCount(): Int = prefs.getInt(KEY_ERROR_COUNT, 0)

    private fun getHistoryArray(): JSONArray =
        JSONArray(prefs.getString(KEY_HISTORY, "[]"))

    private fun getIssuesArray(): JSONArray =
        JSONArray(prefs.getString(KEY_ISSUES, "[]"))

    companion object {
        private const val KEY_HISTORY = "history"
        private const val KEY_ISSUES = "issues"
        private const val KEY_SOLVED_COUNT = "solved_count"
        private const val KEY_ERROR_COUNT = "error_count"
    }
}
