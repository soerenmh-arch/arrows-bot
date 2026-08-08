package com.arrowsbot

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.arrowsbot.databinding.ActivityMainBinding
import com.arrowsbot.service.ScreenCaptureService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            // WICHTIG: Auf manchen Geräten wird die App nach dem System-
            // Freigabedialog nicht automatisch zurück in den Vordergrund
            // geholt. Ein Foreground-Service vom Typ mediaProjection darf
            // aber nur gestartet werden, wenn die App gerade sichtbar ist.
            // Deshalb erzwingen wir das hier explizit, bevor wir den
            // Service starten.
            val bringToFront = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            startActivity(bringToFront)

            val resultData = result.data
            val resultCode = result.resultCode

            binding.statusText.text = "Starte Aufnahme..."

            lifecycleScope.launch {
                delay(400) // kurze Pause, damit die App sicher wieder vorne ist
                val intent = Intent(this@MainActivity, ScreenCaptureService::class.java).apply {
                    putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, resultData)
                }
                startForegroundService(intent)
                attachToEngine()
            }
        } else {
            binding.statusText.text = getString(R.string.projection_denied)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnStart.setOnClickListener { onStartClicked() }
        binding.btnStop.setOnClickListener {
            BotEngine.instance?.stop()
            stopService(Intent(this, ScreenCaptureService::class.java))
            binding.btnStart.isEnabled = true
            binding.btnStop.isEnabled = false
        }
        binding.btnAccessibilitySettings.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.speedSeekBar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                val delay = 800 - (progress * 7L)
                BotEngine.instance?.setSpeed(delay)
            }
            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
        })

        attachToEngine()
    }

    override fun onResume() {
        super.onResume()
        showPendingErrorIfAny()
    }

    private fun showPendingErrorIfAny() {
        val prefs = getSharedPreferences("arrows_bot_debug", Context.MODE_PRIVATE)
        val error = prefs.getString("last_error", null)
        if (error != null) {
            AlertDialog.Builder(this)
                .setTitle("Fehler im Hintergrund-Dienst")
                .setMessage(error)
                .setPositiveButton("OK") { _, _ ->
                    prefs.edit().remove("last_error").apply()
                }
                .setCancelable(false)
                .show()
        }
    }

    private fun onStartClicked() {
        val projectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(projectionManager.createScreenCaptureIntent())
    }

    private fun attachToEngine() {
        lifecycleScope.launch {
            var attempts = 0
            while (BotEngine.instance == null && attempts < 20) {
                delay(200)
                attempts++
            }
            val engine = BotEngine.instance ?: return@launch
            engine.status.collect { status ->
                binding.statusText.text = status.lastMessage
                binding.solvedCountText.text = getString(R.string.levels_solved_format, status.levelsSolved)
                binding.errorCountText.text = getString(R.string.errors_format, status.errors)
                binding.arrowCountText.text = getString(R.string.arrows_remaining_format, status.currentArrowCount)
                binding.btnStart.isEnabled = !status.running
                binding.btnStop.isEnabled = status.running
            }
        }
    }
}
