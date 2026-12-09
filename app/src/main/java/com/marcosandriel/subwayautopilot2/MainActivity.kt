package com.marcosandriel.subwayautopilot2

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("pilot", MODE_PRIVATE) }
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 28, 28, 28)
        }
        val title = TextView(this).apply {
            text = "SUBWAY AUTO PILOT2"
            textSize = 25f
            gravity = Gravity.CENTER
        }
        status = TextView(this).apply {
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 24)
        }
        val enable = Button(this).apply {
            text = "1. Ativar permissão do bot"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val start = Button(this).apply {
            text = "INICIAR BOT"
            setOnClickListener {
                prefs.edit().putBoolean("running", true).apply()
                refresh()
            }
        }
        val stop = Button(this).apply {
            text = "PARAR BOT"
            setOnClickListener {
                prefs.edit().putBoolean("running", false).apply()
                refresh()
            }
        }
        layout.addView(title)
        layout.addView(status)
        layout.addView(enable)
        layout.addView(start)
        layout.addView(stop)
        setContentView(layout)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val active = prefs.getBoolean("running", false)
        status.text = if (active) "Bot ligado. Abra o Subway Surfers." else "Bot parado. Ative a permissão e depois inicie."
    }
}
