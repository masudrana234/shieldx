package com.shieldx.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val requestVpn = 7702
    private val bg = Color.rgb(7, 13, 25)
    private val panel = Color.rgb(17, 27, 44)
    private val mint = Color.rgb(91, 232, 190)
    private val white = Color.rgb(240, 245, 250)
    private val muted = Color.rgb(153, 169, 190)
    private lateinit var status: TextView
    private lateinit var stats: TextView
    private lateinit var protectionGroup: RadioGroup

    private val prefs by lazy { getSharedPreferences("shieldx", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        buildScreen()
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) refresh()
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply { setBackgroundColor(bg); isFillViewport = true }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(28))
        }
        scroll.addView(root)

        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = TextView(this).apply {
            text = "◈  SHIELDX"
            textSize = 25f
            setTextColor(mint)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = .08f
        }
        brandRow.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        brandRow.addView(chip("DNS GUARD"))
        root.addView(brandRow)
        root.addView(text("Private DNS protection, made simple.", 14f, muted).apply {
            setPadding(0, dp(8), 0, dp(22))
        })

        val hero = card()
        hero.addView(text("PROTECTION STATUS", 11f, muted, true))
        status = text("●  Not connected", 23f, white, true).apply { setPadding(0, dp(12), 0, dp(5)) }
        hero.addView(status)
        hero.addView(text("Encrypted DNS filtering through the ShieldX network.", 13f, muted))
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(18), 0, 0)
        }
        val connect = button("Connect protection", mint, bg)
        connect.setOnClickListener {
            val permission = VpnService.prepare(this)
            if (permission != null) startActivityForResult(permission, requestVpn) else startVpn()
        }
        actions.addView(connect, LinearLayout.LayoutParams(0, dp(48), 1f))
        val stop = button("Stop", Color.rgb(42, 57, 76), white)
        stop.setOnClickListener {
            startService(Intent(this, ShieldVpnService::class.java).setAction(ShieldVpnService.ACTION_STOP))
            refresh()
            Toast.makeText(this, "Protection stopped", Toast.LENGTH_SHORT).show()
        }
        val stopParams = LinearLayout.LayoutParams(dp(82), dp(48)).apply { leftMargin = dp(9) }
        actions.addView(stop, stopParams)
        hero.addView(actions)
        root.addView(hero)

        val protection = card()
        protection.addView(text("CONTENT PROTECTION", 11f, muted, true))
        protection.addView(text("Choose your protection level", 17f, white, true).apply {
            setPadding(0, dp(8), 0, dp(5))
        })
        protectionGroup = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
            val saved = prefs.getString("protection_level",
                if (prefs.getBoolean("adult_filter", false)) "moderate" else "basic") ?: "basic"
            val choices = listOf(
                "basic" to "Standard — ads, trackers and basic DNS protection",
                "moderate" to "Moderate — adult blocking + Google/Bing SafeSearch",
                "strong" to "Strong — Moderate + YouTube Restricted Mode"
            )
            choices.forEach { (value, label) ->
                val radio = RadioButton(this@MainActivity).apply {
                    text = label
                    textSize = 13f
                    setTextColor(white)
                    buttonTintList = android.content.res.ColorStateList.valueOf(mint)
                    tag = value
                    setPadding(0, dp(5), 0, dp(5))
                    id = View.generateViewId()
                    isChecked = value == saved
                }
                addView(radio)
            }
            setOnCheckedChangeListener { group, checkedId ->
                val selected = group.findViewById<RadioButton>(checkedId)?.tag as? String ?: "basic"
                prefs.edit()
                    .putString("protection_level", selected)
                    .putBoolean("adult_filter", selected != "basic")
                    .apply()
                Toast.makeText(this@MainActivity, "Protection: " + selected.uppercase(), Toast.LENGTH_SHORT).show()
            }
        }
        protection.addView(protectionGroup)
        protection.addView(text(
            "Moderate uses CleanBrowsing Adult DNS to enforce Google and Bing SafeSearch. Strong uses CleanBrowsing Family DNS, which also enforces YouTube Restricted Mode. These DNS protections also apply in Chrome Incognito when the browser uses ShieldX DNS.",
            12f, muted
        ).apply { setPadding(0, dp(8), 0, 0) })
        root.addView(protection, lpTop())

        val statsCard = card()
        statsCard.addView(text("NETWORK ACTIVITY", 11f, muted, true))
        stats = text("DNS queries  0     Blocked  0", 18f, white, true).apply {
            setPadding(0, dp(12), 0, 0)
        }
        statsCard.addView(stats)
        root.addView(statsCard, lpTop())

        val features = card()
        features.addView(text("SHIELDX FEATURES", 11f, muted, true))
        listOf(
            "Encrypted DNS-over-HTTPS",
            "Ad & tracker domain blocking",
            "Optional adult / NSFW filtering",
            "One-tap VPN protection controls",
            "Lightweight native Android interface"
        ).forEach { item ->
            features.addView(text("✓   $item", 14f, white).apply { setPadding(0, dp(11), 0, 0) })
        }
        root.addView(features, lpTop())

        root.addView(text("Protection applies to DNS requests routed through ShieldX. A separate VPN, custom browser Secure DNS, IPv6/direct-IP traffic or unsupported DNS transports may bypass this DNS-only prototype. Keep Chrome Secure DNS on system/default provider for ShieldX filtering.", 11f, muted).apply {
            setPadding(dp(3), dp(18), dp(3), 0)
        })
        root.addView(text("SHIELDX  •  VERSION 0.5.0", 10f, muted, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(22), 0, 0)
        })
        setContentView(scroll)
        refresh()
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(17), dp(17), dp(17), dp(17))
        background = GradientDrawable().apply {
            setColor(panel)
            cornerRadius = dp(20).toFloat()
            setStroke(dp(1), Color.rgb(35, 50, 70))
        }
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }

    private fun chip(value: String) = TextView(this).apply {
        text = value
        textSize = 10f
        setTextColor(mint)
        setPadding(dp(10), dp(7), dp(10), dp(7))
        background = GradientDrawable().apply {
            setColor(Color.rgb(20, 54, 53))
            cornerRadius = dp(30).toFloat()
        }
    }

    private fun button(value: String, color: Int, textColor: Int) = Button(this).apply {
        text = value
        textSize = 13f
        isAllCaps = false
        setTextColor(textColor)
        background = GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(14).toFloat()
        }
        stateListAnimator = null
    }

    private fun lpTop() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun refresh() {
        val active = prefs.getBoolean("vpn_active", false)
        status.text = if (active) "●  Protection active" else "●  Not connected"
        status.setTextColor(if (active) mint else white)
        stats.text = "DNS queries  ${prefs.getLong("queries", 0)}     Blocked  ${prefs.getLong("blocked", 0)}"
        if (::protectionGroup.isInitialized) {
            val selected = prefs.getString("protection_level",
                if (prefs.getBoolean("adult_filter", false)) "moderate" else "basic") ?: "basic"
            for (i in 0 until protectionGroup.childCount) {
                val child = protectionGroup.getChildAt(i) as? RadioButton ?: continue
                child.isChecked = child.tag == selected
            }
        }
    }

    @Deprecated("Deprecated Android API retained for device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == requestVpn && resultCode == RESULT_OK) startVpn()
    }

    private fun startVpn() {
        val intent = Intent(this, ShieldVpnService::class.java)
        if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        prefs.edit().putBoolean("vpn_active", true).apply()
        refresh()
        Toast.makeText(this, "ShieldX protection started", Toast.LENGTH_SHORT).show()
    }
}
