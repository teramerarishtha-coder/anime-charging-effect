package com.karamatsu.shinju

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.media.MediaPlayer
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var bankaiView: BankaiView
    private lateinit var statusText: TextView
    private lateinit var autoSwitch: Switch
    private lateinit var soundSwitch: Switch

    private var mediaPlayer: MediaPlayer? = null
    private var receiverRegistered = false
    private var backCallback: OnBackInvokedCallback? = null

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> onPluggedStateChanged(true)
                Intent.ACTION_POWER_DISCONNECTED -> onPluggedStateChanged(false)
                Intent.ACTION_BATTERY_CHANGED -> onPluggedStateChanged(isPlugged(intent))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE)

        bankaiView = findViewById(R.id.bankai)
        statusText = findViewById(R.id.status)
        autoSwitch = findViewById(R.id.switch_auto)
        soundSwitch = findViewById(R.id.switch_sound)

        autoSwitch.isChecked = prefs.getBoolean(KEY_AUTO, true)
        soundSwitch.isChecked = prefs.getBoolean(KEY_SOUND, true)
        autoSwitch.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean(KEY_AUTO, checked).apply()
        }
        soundSwitch.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean(KEY_SOUND, checked).apply()
            if (!checked) releaseAudio()
        }
        findViewById<Button>(R.id.button_preview).setOnClickListener { startBankai() }

        bankaiView.onFinished = { finishBankai() }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        // ACTION_BATTERY_CHANGED is sticky: registering returns the current battery state.
        val sticky = if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(powerReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(powerReceiver, filter)
        }
        receiverRegistered = true
        onPluggedStateChanged(sticky != null && isPlugged(sticky))
    }

    override fun onStop() {
        if (receiverRegistered) {
            unregisterReceiver(powerReceiver)
            receiverRegistered = false
        }
        // Never keep animating or playing audio while invisible.
        if (bankaiView.isPlaying) finishBankai()
        super.onStop()
    }

    override fun onDestroy() {
        releaseAudio()
        super.onDestroy()
    }

    /**
     * Single entry point for every charging signal, so the animation can only be
     * triggered once per connection no matter how many broadcasts arrive.
     */
    private fun onPluggedStateChanged(plugged: Boolean) {
        statusText.setText(if (plugged) R.string.status_charging else R.string.status_not_charging)
        statusText.setTextColor(if (plugged) 0xFFC9A85C.toInt() else 0xFF8A8A8A.toInt())

        val alreadyTriggered = prefs.getBoolean(KEY_TRIGGERED, false)
        if (!plugged) {
            if (alreadyTriggered) prefs.edit().putBoolean(KEY_TRIGGERED, false).apply()
            return
        }
        if (alreadyTriggered || !autoSwitch.isChecked || bankaiView.isPlaying) return
        prefs.edit().putBoolean(KEY_TRIGGERED, true).apply()
        startBankai()
    }

    private fun isPlugged(intent: Intent): Boolean =
        intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0

    private fun startBankai() {
        if (bankaiView.isPlaying) return
        enterImmersive()
        bankaiView.visibility = View.VISIBLE
        if (soundSwitch.isChecked) startAudio()
        bankaiView.play()
        registerBackStop()
    }

    private fun finishBankai() {
        bankaiView.stop()
        bankaiView.visibility = View.GONE
        releaseAudio()
        unregisterBackStop()
        exitImmersive()
    }

    private fun startAudio() {
        releaseAudio()
        mediaPlayer = MediaPlayer.create(this, R.raw.bankai)?.apply {
            setOnCompletionListener { releaseAudio() }
            start()
        }
    }

    private fun releaseAudio() {
        mediaPlayer?.let {
            it.setOnCompletionListener(null)
            try {
                if (it.isPlaying) it.stop()
            } catch (_: IllegalStateException) {
            }
            it.release()
        }
        mediaPlayer = null
    }

    // Back stops the animation. API 33+ uses OnBackInvokedDispatcher (predictive back).
    private fun registerBackStop() {
        if (Build.VERSION.SDK_INT >= 33 && backCallback == null) {
            val cb = OnBackInvokedCallback { finishBankai() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb
            )
            backCallback = cb
        }
    }

    private fun unregisterBackStop() {
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
            backCallback = null
        }
    }

    @Deprecated("Used only below API 33")
    override fun onBackPressed() {
        if (bankaiView.isPlaying) finishBankai() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    @Suppress("DEPRECATION")
    private fun enterImmersive() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        }
    }

    @Suppress("DEPRECATION")
    private fun exitImmersive() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.show(WindowInsets.Type.systemBars())
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        }
    }

    companion object {
        private const val PREFS = "karamatsu_prefs"
        private const val KEY_AUTO = "auto_play"
        private const val KEY_SOUND = "sound"
        private const val KEY_TRIGGERED = "triggered_this_connection"
    }
}
