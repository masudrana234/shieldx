package com.shieldx.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val dark = Color.rgb(8, 17, 31)
    private val mint = Color.rgb(84, 224, 189)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = dark
        window.navigationBarColor = dark

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(28, 48, 28, 28)
            setBackgroundColor(dark)
        }
        fun text(value: String, size: Float, color: Int, bold: Boolean = false): TextView =
            TextView(this).apply {
                text = value
                textSize = size
                setTextColor(color)
                if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
                gravity = Gravity.CENTER
            }

        root.addView(text("SHIELDX", 30f, mint, true))
        root.addView(text("DNS protection companion", 15f, Color.LTGRAY))
        root.addView(text(
            "Copy your deployed ShieldX DNS-over-HTTPS endpoint into a compatible DoH client.",
            15f, Color.WHITE
        ).apply { setPadding(0, 28, 0, 24) })

        val endpoint = EditText(this).apply {
            hint = "https://your-worker.workers.dev/dns-query"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setSingleLine(true)
            textSize = 14f
            setPadding(14, 14, 14, 14)
        }
        root.addView(endpoint, LinearLayout.LayoutParams(-1, -2))

        val copy = Button(this).apply {
            text = "COPY DNS ENDPOINT"
            setTextColor(dark)
            setBackgroundColor(mint)
            setOnClickListener {
                val value = endpoint.text.toString().trim()
                if (!value.startsWith("https://") || !value.endsWith("/dns-query")) {
                    Toast.makeText(this@MainActivity, "Enter a valid HTTPS /dns-query URL", Toast.LENGTH_LONG).show()
                } else {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("ShieldX DoH endpoint", value))
                    Toast.makeText(this@MainActivity, "Endpoint copied", Toast.LENGTH_SHORT).show()
                }
            }
        }
        root.addView(copy, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 18 })

        root.addView(text(
            "Note: This companion app does not run a VPN or filter all phone traffic. Android Private DNS uses DNS-over-TLS; this endpoint requires a DoH-compatible client.",
            13f, Color.LTGRAY
        ).apply { setPadding(0, 28, 0, 0) })

        setContentView(root)
    }
}