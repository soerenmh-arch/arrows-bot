package com.arrowsbot

import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.arrowsbot.databinding.ActivityMainBinding
import com.arrowsbot.service.ScreenCaptureService
import kotlinx.coroutines.launch

/**
 * Einfache Steuer-UI: Start/Stop, Statusanzeige, Zugriff auf die nötigen
 * Berechtigungen (Bildschirmaufnahme + Accessibility-Service, siehe
 * Lastenheft "Benutzeroberfläche").
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var botEngine: BotEngine

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val intent = Intent(this, ScreenCaptureService::class.java).apply {
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, result.data)
            }
            startForegroundService(intent)
            botEngine.start(lifecycleScope)
        } else {
            binding.statusText.text = getString(R.string.projection_denied)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        botEngine = BotEngine(applicationContext)

        binding.btnStart.setOnClickListener { onStartClicked() }
        binding.btnStop.setOnClickListener { botEngine.stop() }
        binding.btnAccessibilitySettings.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.speedSeekBar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                // 0..100 -> 800ms (langsam/sicher) .. 100ms (schnell)
                val delay = 800 - (progress * 7L)
                botEngine.setSpeed(delay)
            }
            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
        })

        observeStatus()
    }

    private fun onStartClicked() {
        val projectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(projectionManager.createScreenCaptureIntent())
    }

    private fun observeStatus() {
        lifecycleScope.launch {
            botEngine.status.collect { status ->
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
