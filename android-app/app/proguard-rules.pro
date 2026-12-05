-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable

# Keep all app models & kotlinx.serialization serializers
-keep class com.bhavishya.messenger.data.model.** { *; }
-keep class com.bhavishya.messenger.data.ToroshiaDailyCache { *; }
-keep class com.bhavishya.messenger.data.ToroshiaDailyCache$* { *; }
-keep,includedescriptorclasses class com.bhavishya.messenger.**$$serializer { *; }
-keepclassmembers class com.bhavishya.messenger.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}

# Firebase, OneSignal, Media3, OkHttp, Coil
-keep class com.google.firebase.** { *; }
-keep class com.onesignal.** { *; }
-keep class coil3.** { *; }
-dontwarn com.google.firebase.**
-dontwarn com.onesignal.**
-dontwarn coil3.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
