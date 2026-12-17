package com.bhavishya.callalerts

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class IncomingCallActivity : Activity() {
    private val background = Color.rgb(10, 15, 27)
    private val muted = Color.rgb(166, 178, 199)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = background
        window.navigationBarColor = background
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.navigationBarDividerColor = Color.TRANSPARENT
        }

        val callId = intent.getStringExtra(CallAlertService.EXTRA_CALL_ID).orEmpty()
        val caller = intent.getStringExtra(CallAlertService.EXTRA_CALLER).orEmpty().ifBlank { "Bhavishya user" }
        val callType = intent.getStringExtra(CallAlertService.EXTRA_CALL_TYPE).orEmpty()
        val callUrl = intent.getStringExtra(CallAlertService.EXTRA_CALL_URL).orEmpty()

        when (intent.action) {
            ACTION_ACCEPT -> returnToWebsite(callId, callUrl, "accept")
            ACTION_REJECT -> returnToWebsite(callId, callUrl, "reject")
            else -> showIncomingCall(caller, callType, callId, callUrl)
        }
    }

    private fun showIncomingCall(caller: String, callType: String, callId: String, callUrl: String) {
        val isVideo = callType.equals("video", ignoreCase = true)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(26), dp(28), dp(26), dp(30))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(18, 29, 49), this@IncomingCallActivity.background, Color.rgb(7, 12, 23))
            )
        }

        val brand = TextView(this).apply {
            text = "BHAVISHYA  •  CALLING"
            textSize = 12f
            letterSpacing = 0.18f
            setTextColor(Color.rgb(157, 184, 224))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        root.addView(brand, LinearLayout.LayoutParams(-1, dp(34)))

        val spacerTop = View(this)
        root.addView(spacerTop, LinearLayout.LayoutParams(1, 0, 0.8f))

        val callLabel = TextView(this).apply {
            text = if (isVideo) "INCOMING VIDEO CALL" else "INCOMING VOICE CALL"
            textSize = 12f
            letterSpacing = 0.16f
            setTextColor(muted)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        root.addView(callLabel, LinearLayout.LayoutParams(-1, dp(30)))

        val avatarFrame = FrameLayout(this)
        val avatarSize = dp(176)
        val halo = View(this).apply {
            background = circle(Color.TRANSPARENT, Color.rgb(91, 151, 230), dp(2))
            alpha = 0.55f
        }
        val avatar = TextView(this).apply {
            text = initials(caller)
            textSize = 42f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(74, 125, 194), Color.rgb(88, 83, 171))
            ).apply { shape = GradientDrawable.OVAL }
            elevation = dp(8).toFloat()
            contentDescription = "Caller avatar for $caller"
        }
        avatarFrame.addView(halo, FrameLayout.LayoutParams(avatarSize, avatarSize, Gravity.CENTER))
        avatarFrame.addView(avatar, FrameLayout.LayoutParams(dp(142), dp(142), Gravity.CENTER))
        val avatarParams = LinearLayout.LayoutParams(avatarSize, avatarSize).apply {
            topMargin = dp(24)
            bottomMargin = dp(24)
        }
        root.addView(avatarFrame, avatarParams)

        ObjectAnimator.ofFloat(halo, View.ALPHA, 0.22f, 0.72f, 0.22f).apply {
            duration = 2200
            repeatCount = ValueAnimator.INFINITE
            start()
        }
        ObjectAnimator.ofFloat(halo, View.SCALE_X, 0.94f, 1.08f, 0.94f).apply {
            duration = 2200
            repeatCount = ValueAnimator.INFINITE
            start()
        }
        ObjectAnimator.ofFloat(halo, View.SCALE_Y, 0.94f, 1.08f, 0.94f).apply {
            duration = 2200
            repeatCount = ValueAnimator.INFINITE
            start()
        }

        val name = TextView(this).apply {
            text = caller
            textSize = 29f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        root.addView(name, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))

        val subtitle = TextView(this).apply {
            text = "Bhavishya contact"
            textSize = 14f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        root.addView(subtitle, LinearLayout.LayoutParams(-1, dp(34)))

        val spacerBottom = View(this)
        root.addView(spacerBottom, LinearLayout.LayoutParams(1, 0, 1f))

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        actions.addView(actionButton("✕", "Decline", Color.rgb(225, 69, 83)) {
            returnToWebsite(callId, callUrl, "reject")
        }, actionLayoutParams())
        actions.addView(actionButton("✓", "Accept", Color.rgb(35, 184, 112)) {
            returnToWebsite(callId, callUrl, "accept")
        }, actionLayoutParams())
        root.addView(actions, LinearLayout.LayoutParams(-1, dp(104)))

        val footer = TextView(this).apply {
            text = "Swipe-free • Tap to answer"
            textSize = 12f
            setTextColor(Color.rgb(119, 135, 159))
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        }
        root.addView(footer, LinearLayout.LayoutParams(-1, dp(30)))

        setContentView(root)
    }

    private fun actionButton(symbol: String, label: String, color: Int, onClick: () -> Unit): LinearLayout {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = label
            setOnClickListener { onClick() }
        }
        val icon = TextView(this).apply {
            text = symbol
            textSize = 27f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = circle(color)
            elevation = dp(5).toFloat()
        }
        column.addView(icon, LinearLayout.LayoutParams(dp(68), dp(68)))
        column.addView(TextView(this).apply {
            text = label
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, dp(8), 0, 0)
        }, LinearLayout.LayoutParams(-1, dp(28)))
        return column
    }

    private fun circle(color: Int, strokeColor: Int? = null, strokeWidth: Int = 0) =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            if (strokeColor != null) setStroke(strokeWidth, strokeColor)
        }

    private fun actionLayoutParams() = LinearLayout.LayoutParams(0, dp(104), 1f)

    private fun initials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            parts.isEmpty() -> "B"
            parts.size == 1 -> parts[0].take(1).uppercase()
            else -> (parts.first().take(1) + parts.last().take(1)).uppercase()
        }
    }

    private fun returnToWebsite(callId: String, callUrl: String, action: String) {
        stopService(Intent(this, CallAlertService::class.java))
        if (!callId.matches(Regex("[A-Za-z0-9_-]{8,80}"))) {
            finish()
            return
        }
        val parsed = Uri.parse(callUrl)
        val base = if (parsed.scheme == "https" && !parsed.host.isNullOrBlank()) {
            parsed
        } else {
            Uri.parse(CallAlertsApplication.CALLING_SITE_URL)
        }
        val handoffUrl = base.buildUpon()
            .clearQuery()
            .appendQueryParameter("incomingCall", callId)
            .appendQueryParameter(if (action == "accept") "acceptCall" else "rejectCall", "1")
            .build()
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW, handoffUrl)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (error: Exception) {
            Toast.makeText(this, "Could not open the website to continue this call.", Toast.LENGTH_LONG).show()
        }
        finish()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val ACTION_ACCEPT = "com.bhavishya.callalerts.ACCEPT"
        const val ACTION_REJECT = "com.bhavishya.callalerts.REJECT"
    }
}
