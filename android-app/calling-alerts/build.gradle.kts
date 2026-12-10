plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.bhavishya.callalerts"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.bhavishya.callalerts"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("com.onesignal:OneSignal:[5.1.6, 5.1.99]")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
