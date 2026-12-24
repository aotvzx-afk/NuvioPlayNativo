package com.nuvio.play

import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** Tela de licencas (LGPL libVLC, Hybrid Engine teste). */
class LicensesActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = try {
            assets.open("NOTICE-libvlc.txt")
                .bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            "libVLC - LGPL v2.1 - https://www.videolan.org"
        }
        val view = TextView(this)
        view.text = text
        view.textSize = 14f
        view.setPadding(48, 48, 48, 48)
        val scroll = ScrollView(this)
        scroll.addView(view)
        setContentView(scroll)
    }
}
