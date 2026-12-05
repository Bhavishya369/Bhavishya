package com.bhavishya.messenger

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Base64
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.Options
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.bhavishya.messenger.core.CryptoManager
import com.bhavishya.messenger.data.AppConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.onesignal.OneSignal
import okio.Buffer
import okio.FileSystem
import java.net.URLDecoder

class MessengerApplication : Application(), SingletonImageLoader.Factory {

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

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(DataUriKeyer())
                add(DataUriFetcherFactory())
                add(OkHttpNetworkFetcherFactory())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
                add(VideoFrameDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(128L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()
    }

    private class DataUriKeyer : Keyer<Uri> {
        override fun key(data: Uri, options: Options): String? {
            if (!data.scheme.equals("data", ignoreCase = true)) return null
            return "data_sha256_${CryptoManager.sha256Hex(data.toString())}"
        }
    }

    private class DataUriFetcherFactory : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            if (!data.scheme.equals("data", ignoreCase = true)) return null
            return DataUriFetcher(data.toString())
        }
    }

    private class DataUriFetcher(private val rawUri: String) : Fetcher {
        override suspend fun fetch(): FetchResult? {
            val commaIdx = rawUri.indexOf(',')
            if (commaIdx < 5) return null
            val header = rawUri.substring(5, commaIdx)
            val payload = rawUri.substring(commaIdx + 1)
            val mimeType = header.substringBefore(';').trim().ifBlank { "image/jpeg" }
            val isBase64 = header.contains(";base64", ignoreCase = true)
            val bytes = if (isBase64) {
                Base64.decode(payload, Base64.DEFAULT)
            } else {
                URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
            }
            if (bytes.isEmpty()) return null
            val buffer = Buffer().apply { write(bytes) }
            return SourceFetchResult(
                source = ImageSource(source = buffer, fileSystem = FileSystem.SYSTEM),
                mimeType = mimeType,
                dataSource = DataSource.MEMORY
            )
        }
    }

    companion object {
        const val CHANNEL_MESSAGES = "secret_messenger_messages"
    }
}
