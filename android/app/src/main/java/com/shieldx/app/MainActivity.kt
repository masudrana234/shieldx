package com.shieldx.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.VpnService
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val requestVpn = 7702
    private val dark = Color.rgb(8, 17, 31)
    private val mint = Color.rgb(84, 224, 189)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = dark
        window.navigationBarColor = dark
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 48, 28, 28)
            setBackgroundColor(dark)
        }
        fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
            TextView(this).apply {
                text = value; textSize = size; setTextColor(color)
                if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(0, 12, 0, 12)
            }
        root.addView(label("SHIELDX", 30f, mint, true))
        root.addView(label("DNS protection · experimental", 16f, Color.LTGRAY))
        root.addView(label(
            "ShieldX routes IPv4 DNS requests (UDP/53) through its encrypted DNS-over-HTTPS service. Other traffic is not filtered by this prototype.",
            15f, Color.WHITE
        ))
        val start = Button(this).apply {
            text = "ENABLE DNS PROTECTION"
            setOnClickListener {
                val permission = VpnService.prepare(this@MainActivity)
                if (permission != null) startActivityForResult(permission, requestVpn)
                else startVpn()
            }
        }
        root.addView(start)
        root.addView(Button(this).apply {
            text = "STOP PROTECTION"
            setOnClickListener {
                startService(Intent(this@MainActivity, ShieldVpnService::class.java).setAction(ShieldVpnService.ACTION_STOP))
                Toast.makeText(this@MainActivity, "ShieldX stop requested", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(label(
            "Limitations: IPv4 UDP DNS only. IPv6, TCP DNS, DNS-over-TLS from apps, and non-DNS ad blocking are not covered. If the DNS service is unreachable, DNS queries may time out. This is a prototype, not antivirus software.",
            13f, Color.LTGRAY
        ))
        setContentView(root)
    }

    @Deprecated("Deprecated in Android API; retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == requestVpn && resultCode == RESULT_OK) startVpn()
    }

    private fun startVpn() {
        val intent = Intent(this, ShieldVpnService::class.java)
        if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        Toast.makeText(this, "ShieldX DNS protection started", Toast.LENGTH_LONG).show()
    }
}