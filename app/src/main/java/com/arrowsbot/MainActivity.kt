package com.arrowsbot

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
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
            handleProjectionGranted(result.resultCode, result.data!!)
        } else {
            binding.statusText.text = getString(R.string.projection_denied)
        }
    }

    private val fgsPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            // Permission erteilt, nun den Screencast-Dialog anfordern
            requestScreenCapture()
        } else {
            binding.statusText.text = "FOREGROUND_SERVICE_MEDIA_PROJECTION Permission erforderlich"
        }
    }

    private fun handleProjectionGranted(resultCode: Int, data: Intent) {
        lifecycleScope.launch {
            try {
                // Schritt 1: Zuerst den Dienst starten (noch ohne Projection),
                // damit er sicher als Foreground-Service vom Typ
                // mediaProjection registriert ist.
                binding.statusText.text = "Starte Dienst..."
                val startIntent = Intent(this@MainActivity, ScreenCaptureService::class.java)
                ContextCompat.startForegroundService(this@MainActivity, startIntent)

                // Warten bis der Dienst bestaetigt, dass er als Foreground laeuft.
                var attempts = 0
                while (!ScreenCaptureService.isForegroundActive && attempts < 30) {
                    delay(100)
                    attempts++
                }

                if (!ScreenCaptureService.isForegroundActive) {
                    binding.statusText.text = "Dienst wurde nicht rechtzeitig aktiv"
                    return@launch
                }

                // Schritt 2: Jetzt, wo der Dienst nachweislich laeuft, die
                // Projection holen.
                binding.statusText.text = "Dienst laeuft, hole Projection..."
                val mediaProjectionManager =
                    getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                val projection = mediaProjectionManager.getMediaProjection(resultCode, data)
                ScreenCaptureService.pendingProjection = projection

                // Schritt 3: Dem (bereits laufenden) Dienst mitteilen, dass
                // die Projection jetzt bereitsteht.
                val attachIntent = Intent(this@MainActivity, ScreenCaptureService::class.java).apply {
                    action = ScreenCaptureService.ACTION_ATTACH_PROJECTION
                }
                ContextCompat.startForegroundService(this@MainActivity, attachIntent)
                attachToEngine()

            } catch (e: Throwable) {
                binding.statusText.text = "Fehler beim Holen der Projection: ${e.message}"
            }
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
        binding.statusText.text = "Fordere Freigabe an..."
        
        // Android 14+ benötigt FOREGROUND_SERVICE_MEDIA_PROJECTION Permission
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (ContextCompat.checkSelfPermission(
                this, 
                android.Manifest.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION
            ) != PackageManager.PERMISSION_GRANTED) {
                fgsPermissionLauncher.launch(android.Manifest.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION)
                return
            }
        }
        
        requestScreenCapture()
    }

    private fun requestScreenCapture() {
        val mediaProjectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mediaProjectionManager.createScreenCaptureIntent())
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
