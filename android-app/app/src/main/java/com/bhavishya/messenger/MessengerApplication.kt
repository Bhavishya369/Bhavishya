package com.bhavishya.messenger

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.bhavishya.messenger.data.AppConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.onesignal.OneSignal

class MessengerApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        initFirebaseProgrammatically()
        createNotificationChannels()
        initOneSignal()
    }

    private fun initFirebaseProgrammatically() {
        if (FirebaseApp.getApps(this).isEmpty()) {
            val options = FirebaseOptions.Builder()
                .setApiKey("AIzaSyAnRpupObYmukI2-VfsVmxL4UTfFF7xSCg")
                .setApplicationId("1:10438001798:web:d4d8b607266f2502a2fd07")
                .setDatabaseUrl("https://secret-notes-6c2ca-default-rtdb.firebaseio.com")
                .setProjectId("secret-notes-6c2ca")
                .setGcmSenderId("10438001798")
                .setStorageBucket("secret-notes-6c2ca.appspot.com")
                .build()
            FirebaseApp.initializeApp(this, options)
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_MESSAGES,
                "Secret Messenger Notifications",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "New message and summon alerts"
                enableVibration(true)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun initOneSignal() {
        runCatching {
            OneSignal.initWithContext(this, AppConfig.ONESIGNAL_APP_ID)
        }
    }

    companion object {
        const val CHANNEL_MESSAGES = "secret_messenger_messages"
    }
}
