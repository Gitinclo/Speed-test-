# PulseNet R8 / ProGuard Release Hardening Rules

# Preserve sanitized stack trace line numbers without exposing source filenames
-keepattributes SourceFile,LineNumberTable,RuntimeVisibleAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# Kotlinx Serialization (Navigation Compose @Serializable routes & JSON models)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.**$$serializer { *; }
-keepclassmembers class com.example.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.example.ui.navigation.PulseNetRoute** { *; }

# Strip verbose/debug/info Log calls in release builds to shrink DEX & avoid runtime log string allocations
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Room Database Entities, DAOs, and Generated Implementations
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.example.data.local.PulseNetDatabase_Impl { *; }

# WorkManager Workers instantiated via reflection
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.example.worker.** { *; }

# Google Play Billing Library (keep only manifest-instantiated proxy activities; library ships consumer rules)
-keep class com.android.billingclient.api.ProxyBillingActivity { *; }
-keep class com.android.billingclient.api.ProxyBillingActivityV2 { *; }
-dontwarn com.android.billingclient.api.**

# OkHttp / Okio optional JVM platform classes (Conscrypt, BouncyCastle, OpenJSSE)
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn kotlin.annotations.jvm.**
