package com.bhavishya.callalerts

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationManagerCompat
import com.onesignal.OneSignal
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

class MainActivity : Activity() {
    private val scope = MainScope()
    private lateinit var pairingCode: EditText
    private lateinit var status: TextView
    private lateinit var pairButton: Button
    private lateinit var deviceId: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        deviceId = getSharedPreferences(CallAlertsPreferences.FILE_NAME, MODE_PRIVATE).getString(CallAlertsPreferences.KEY_DEVICE_ID, null)
            ?: UUID.randomUUID().toString().also {
                getSharedPreferences(CallAlertsPreferences.FILE_NAME, MODE_PRIVATE).edit().putString(CallAlertsPreferences.KEY_DEVICE_ID, it).apply()
            }
        showPairingScreen()
        startBackgroundListener()
    }

    private fun showPairingScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(32), dp(24), dp(32))
            setBackgroundColor(android.graphics.Color.rgb(17, 19, 29))
        }
        root.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 28f
            setTextColor(android.graphics.Color.WHITE)
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "This plugin provides incoming Bhavishya Calling alerts outside the browser. It uses your phone's default ringtone; accepting opens the website to continue the call."
            textSize = 16f
            setTextColor(android.graphics.Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(20))
        })
        val enableButton = Button(this).apply {
            text = "Enable call notifications"
            setOnClickListener { requestNotifications() }
        }
        root.addView(enableButton, fullWidthParams())

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val fullScreenButton = Button(this).apply {
                text = "Allow full-screen call pop-ups"
                setOnClickListener { openFullScreenSettings() }
                visibility = if (getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) View.GONE else View.VISIBLE
            }
            root.addView(fullScreenButton, fullWidthParams())
        }

        root.addView(TextView(this).apply {
            text = "1. Sign in to Calling on the website.  2. Choose This device → Link calling plugin.  3. Enter the one-time code below."
            textSize = 14f
            setTextColor(android.graphics.Color.LTGRAY)
            setPadding(0, dp(18), 0, dp(8))
        })
        pairingCode = EditText(this).apply {
            hint = "One-time pairing code"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setSingleLine(true)
            setTextColor(android.graphics.Color.WHITE)
            setHintTextColor(android.graphics.Color.GRAY)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(android.graphics.Color.rgb(35, 40, 54))
        }
        root.addView(pairingCode, fullWidthParams())

        pairButton = Button(this).apply {
            text = "Link this device"
            setOnClickListener { linkDevice() }
        }
        root.addView(pairButton, fullWidthParams())

        status = TextView(this).apply {
            text = "A linked device receives calls for your Calling account. Pairing codes expire 15 minutes after they are first generated; use the remaining time shown on the website."
            textSize = 14f
            setTextColor(android.graphics.Color.LTGRAY)
            setPadding(0, dp(14), 0, 0)
        }
        root.addView(status, fullWidthParams())

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            return
        }
        scope.launch {
            val granted = OneSignal.Notifications.requestPermission(false)
            if (granted && NotificationManagerCompat.from(this@MainActivity).areNotificationsEnabled()) {
                if (!startBackgroundListener()) return@launch
                status.text = "Notifications enabled. If the device is not paired yet, enter the website's one-time code."
            } else {
                status.text = "Allow notifications in Android settings to receive incoming-call alerts."
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATIONS) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                requestNotifications()
            } else {
                status.text = "Allow notifications in Android settings to receive incoming-call alerts."
            }
        }
    }

    private fun openFullScreenSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        if (getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) return
        try {
            startActivity(
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
                    .setData(Uri.parse("package:$packageName"))
            )
        } catch (error: Exception) {
            status.text = "Enable full-screen notifications for Bhavishya Calling Plugin in Android settings."
        }
    }

    private fun startBackgroundListener(): Boolean {
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return false
        try {
            CallListenerService.start(this)
            return true
        } catch (error: Exception) {
            getSharedPreferences(CallAlertsPreferences.FILE_NAME, MODE_PRIVATE)
                .edit()
                .putBoolean(CallAlertsPreferences.KEY_BACKGROUND_LISTENER_ENABLED, false)
                .apply()
            status.text = "Background call listener could not start: ${error.message ?: "Android blocked the service."}"
            return false
        }
    }

    private fun linkDevice() {
        val code = pairingCode.text.toString().filterNot(Char::isWhitespace)
        if (code.isBlank()) {
            status.text = "Enter the one-time code shown in Calling settings on the website."
            return
        }
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            status.text = "Enable notifications before linking this device."
            requestNotifications()
            return
        }
        val playerId = OneSignal.User.pushSubscription.id.orEmpty()
        if (playerId.isBlank()) {
            status.text = "OneSignal is still registering this device. Enable notifications, wait a moment, then try again."
            requestNotifications()
            return
        }

        pairButton.isEnabled = false
        status.text = "Linking this device…"
        Thread {
            try {
                val body = JSONObject()
                    .put("code", code)
                    .put("deviceId", deviceId)
                    .put("playerId", playerId)
                    .put("platform", "android")
                val response = postJson("${CallAlertsApplication.PUSH_SERVER_URL}/calling/native-link/claim", body)
                runOnUiThread {
                    pairingCode.text.clear()
                    status.text = "Linked to ${response.optString("name", "your Calling account")}. Incoming calls will ring here; Accept opens the website call."
                    pairButton.isEnabled = true
                }
            } catch (error: Exception) {
                runOnUiThread {
                    status.text = error.message ?: "Could not link this device. Generate a fresh code on the website and try again."
                    pairButton.isEnabled = true
                }
            }
        }.start()
    }

    private fun postJson(url: String, body: JSONObject): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val responseCode = connection.responseCode
            val responseStream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
            val payload = responseStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val response = runCatching { JSONObject(payload) }.getOrElse { JSONObject() }
            if (responseCode !in 200..299) {
                throw IllegalStateException(response.optString("error").ifBlank { "Pairing failed (HTTP $responseCode)." })
            }
            return response
        } finally {
            connection.disconnect()
        }
    }

    private fun fullWidthParams() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply {
        bottomMargin = dp(8)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_NOTIFICATIONS = 28
    }
}
