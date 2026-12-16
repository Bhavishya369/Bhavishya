package com.bhavishya.callalerts

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.InputType
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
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
    private lateinit var autoStartCheckBox: CheckBox
    private lateinit var backgroundCheckBox: CheckBox
    private var updatingOptions = false
    private lateinit var deviceId: String
    private val ringtoneTestHandler = Handler(Looper.getMainLooper())
    private var ringtoneTestPlayer: CallRingtonePlayer? = null
    private val preferences by lazy { getSharedPreferences(CallAlertsPreferences.FILE_NAME, MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        deviceId = getSharedPreferences(CallAlertsPreferences.FILE_NAME, MODE_PRIVATE).getString(CallAlertsPreferences.KEY_DEVICE_ID, null)
            ?: UUID.randomUUID().toString().also {
                getSharedPreferences(CallAlertsPreferences.FILE_NAME, MODE_PRIVATE).edit().putString(CallAlertsPreferences.KEY_DEVICE_ID, it).apply()
            }
        showPairingScreen()
        restoreLinkedState()
        if (preferences.getBoolean(CallAlertsPreferences.KEY_BACKGROUND_LISTENER_ENABLED, false) &&
            NotificationManagerCompat.from(this).areNotificationsEnabled()
        ) {
            startBackgroundListener()
        }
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
            text = "Enable background call alerts"
            setOnClickListener { confirmBackgroundAccess() }
        }
        root.addView(enableButton, fullWidthParams())

        backgroundCheckBox = CheckBox(this).apply {
            text = "Keep call alerts running when the plugin is closed"
            setTextColor(android.graphics.Color.WHITE)
            isChecked = preferences.getBoolean(CallAlertsPreferences.KEY_BACKGROUND_LISTENER_ENABLED, false)
            setOnCheckedChangeListener { _, checked ->
                if (updatingOptions) return@setOnCheckedChangeListener
                if (checked) {
                    confirmBackgroundAccess()
                } else {
                    CallListenerService.stop(this@MainActivity)
                    status.text = "Background call alerts are turned off."
                }
            }
        }
        root.addView(backgroundCheckBox, fullWidthParams())

        autoStartCheckBox = CheckBox(this).apply {
            text = "Start call alerts automatically after device restart"
            setTextColor(android.graphics.Color.WHITE)
            isChecked = preferences.getBoolean(CallAlertsPreferences.KEY_AUTO_START_AFTER_BOOT, false)
            setOnCheckedChangeListener { _, checked ->
                if (updatingOptions) return@setOnCheckedChangeListener
                if (checked) {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Start after device restart?")
                        .setMessage("If you allow this, Bhavishya Calling will try to restore background call alerts after your phone restarts. This works only while background call alerts and notifications remain enabled. Some phone manufacturers may still apply their own startup restrictions.")
                        .setPositiveButton("Allow") { _, _ -> setAutoStartOption(true) }
                        .setNegativeButton("Not now") { _, _ -> setAutoStartOption(false) }
                        .show()
                } else {
                    setAutoStartOption(false)
                }
            }
        }
        root.addView(autoStartCheckBox, fullWidthParams())

        val batteryButton = Button(this).apply {
            text = "Battery and background restrictions"
            setOnClickListener { showBatteryOptimizationPrompt() }
        }
        root.addView(batteryButton, fullWidthParams())

        val testRingtoneButton = Button(this).apply {
            text = "Test ringtone"
            setOnClickListener { testRingtone() }
        }
        root.addView(testRingtoneButton, fullWidthParams())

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

    private fun testRingtone() {
        stopRingtoneTest()
        ringtoneTestPlayer = CallRingtonePlayer(this).also { player ->
            if (player.play()) {
                status.text = "Ringtone test is playing for 8 seconds. If you cannot hear it, check silent mode, ringtone volume and Do Not Disturb."
                ringtoneTestHandler.postDelayed({
                    stopRingtoneTest()
                    status.text = "Ringtone test finished."
                }, 8_000L)
            } else {
                status.text = "Ringtone test could not start. Check your phone's sound settings."
            }
        }
    }

    private fun stopRingtoneTest() {
        ringtoneTestHandler.removeCallbacksAndMessages(null)
        ringtoneTestPlayer?.stop()
        ringtoneTestPlayer = null
    }

    private fun restoreLinkedState() {
        if (preferences.getBoolean(CallAlertsPreferences.KEY_DEVICE_LINKED, false)) {
            val accountName = preferences.getString(CallAlertsPreferences.KEY_LINKED_ACCOUNT, null)
                ?.takeIf { it.isNotBlank() } ?: "your Calling account"
            status.text = "Connected to $accountName. Checking background call alerts…"
        }
    }

    private fun confirmBackgroundAccess() {
        AlertDialog.Builder(this)
            .setTitle("Enable background call alerts?")
            .setMessage(
                "Bhavishya Calling needs permission to show call notifications and run a visible background service while the plugin is closed. Android will show an ongoing notification while it is active. You can turn it off at any time."
            )
            .setPositiveButton("Continue") { _, _ -> requestNotifications() }
            .setNegativeButton("Not now") { _, _ ->
                setBackgroundOption(preferences.getBoolean(CallAlertsPreferences.KEY_BACKGROUND_LISTENER_ENABLED, false))
            }
            .show()
    }

    private fun showBatteryOptimizationPrompt() {
        val powerManager = getSystemService(PowerManager::class.java)
        if (powerManager.isIgnoringBatteryOptimizations(packageName)) {
            status.text = "Battery optimization is already disabled for this app."
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Allow background activity")
            .setMessage(
                "Battery restrictions can delay call alerts on some phones. You can review Android's battery optimization settings and allow Bhavishya Calling to run without standard battery restrictions. This is optional and may use more battery."
            )
            .setPositiveButton("Open battery settings") { _, _ ->
                try {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(Uri.parse("package:$packageName")))
                }
            }
            .setNegativeButton("Later", null)
            .show()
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
                if (!startBackgroundListener()) {
                    setBackgroundOption(false)
                    return@launch
                }
                setBackgroundOption(true)
                status.text = if (preferences.getBoolean(CallAlertsPreferences.KEY_DEVICE_LINKED, false)) {
                    "Connected to ${preferences.getString(CallAlertsPreferences.KEY_LINKED_ACCOUNT, "your Calling account")}. Background call alerts are active."
                } else {
                    "Notifications enabled. Enter the website's one-time code to link this phone."
                }
            } else {
                CallListenerService.stop(this@MainActivity)
                setBackgroundOption(false)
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
                setBackgroundOption(false)
                status.text = "Allow notifications in Android settings to receive incoming-call alerts."
            }
        }
    }

    private fun setBackgroundOption(enabled: Boolean) {
        updatingOptions = true
        backgroundCheckBox.isChecked = enabled
        updatingOptions = false
    }

    private fun setAutoStartOption(enabled: Boolean) {
        updatingOptions = true
        autoStartCheckBox.isChecked = enabled
        updatingOptions = false
        preferences.edit()
            .putBoolean(CallAlertsPreferences.KEY_AUTO_START_AFTER_BOOT, enabled)
            .apply()
        status.text = if (enabled) {
            "Automatic startup is enabled. Keep background call alerts enabled as well."
        } else {
            "Automatic startup after device restart is disabled."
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
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            if (preferences.getBoolean(CallAlertsPreferences.KEY_DEVICE_LINKED, false)) {
                val accountName = preferences.getString(CallAlertsPreferences.KEY_LINKED_ACCOUNT, "your Calling account")
                status.text = "Connected to $accountName, but Android notifications are disabled. Enable notifications to receive calls."
            }
            return false
        }
        try {
            CallListenerService.start(this)
            if (preferences.getBoolean(CallAlertsPreferences.KEY_DEVICE_LINKED, false)) {
                val accountName = preferences.getString(CallAlertsPreferences.KEY_LINKED_ACCOUNT, "your Calling account")
                status.text = "Connected to $accountName. Background call alerts are active on this phone."
            }
            return true
        } catch (error: Exception) {
            getSharedPreferences(CallAlertsPreferences.FILE_NAME, MODE_PRIVATE)
                .edit()
                .putBoolean(CallAlertsPreferences.KEY_BACKGROUND_LISTENER_ENABLED, false)
                .apply()
            setBackgroundOption(false)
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
            confirmBackgroundAccess()
            return
        }
        val playerId = OneSignal.User.pushSubscription.id.orEmpty()
        if (playerId.isBlank()) {
            status.text = "OneSignal is still registering this device. Enable notifications, wait a moment, then try again."
            confirmBackgroundAccess()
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
                    val accountName = response.optString("name", "your Calling account").ifBlank { "your Calling account" }
                    preferences.edit()
                        .putBoolean(CallAlertsPreferences.KEY_DEVICE_LINKED, true)
                        .putString(CallAlertsPreferences.KEY_LINKED_ACCOUNT, accountName)
                        .putString(CallAlertsPreferences.KEY_ONESIGNAL_PLAYER_ID, playerId)
                        .apply()
                    status.text = "Connected to $accountName. Background call alerts are active on this phone, even when the browser is closed."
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
        stopRingtoneTest()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_NOTIFICATIONS = 28
    }
}
