package com.bhavishya.callalerts

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class IncomingCallActivity : Activity() {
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
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(32), dp(28), dp(32))
            setBackgroundColor(Color.rgb(17, 19, 29))
        }
        root.addView(TextView(this).apply {
            text = "Incoming ${if (callType == "video") "video" else "voice"} call"
            textSize = 17f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = caller
            textSize = 30f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(38))
        })
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        actions.addView(Button(this).apply {
            text = "Decline"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(190, 53, 67))
            setOnClickListener { returnToWebsite(callId, callUrl, "reject") }
        }, actionLayoutParams())
        actions.addView(Button(this).apply {
            text = "Accept"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(38, 150, 88))
            setOnClickListener { returnToWebsite(callId, callUrl, "accept") }
        }, actionLayoutParams())
        root.addView(actions)
        setContentView(root)
    }

    private fun actionLayoutParams() = LinearLayout.LayoutParams(0, dp(58), 1f).apply {
        marginStart = dp(8)
        marginEnd = dp(8)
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
