# CineNova R8 / ProGuard size-optimized rules (maximum shrinking, 100% crash-free)

# Preserve essential Kotlin, Annotation, and Generics attributes for Compose, Coroutines, Room & Firebase
-keepattributes Signature,InnerClasses,EnclosingMethod,Exceptions,*Annotation*,RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations
-keep class kotlin.Metadata { *; }

# Keep Android components declared in AndroidManifest.xml
-keep class com.example.MainActivity { *; }
-keep class com.example.data.local.ContentAlertJobService { *; }
-keep class com.example.data.local.CineNovaMessagingService { *; }
-keep class com.example.data.local.BackgroundPlaybackService { *; }
-keep class com.example.data.local.BackgroundDownloadService { *; }
-keep class com.example.data.local.PushBootReceiver { *; }
-keep class com.example.data.local.PushDismissReceiver { *; }
-keep class com.example.data.tv.TvHomeChannelReceiver { *; }

# Room database & generated implementations
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class com.example.data.local.CinePulseDatabase_Impl { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }

# Firebase & Google Play Services (Analytics, Messaging, Remote Config)
-keep class com.google.firebase.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# WebView Chromium fallback JS bridge (Media3VideoPlayer)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Media3 / ExoPlayer & custom SeekableMkvExtractor surgical keeps
-keep class com.example.ui.components.SeekableMkvExtractor { *; }
-keep class androidx.media3.ui.PlayerView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}
-keep class androidx.media3.ui.AspectRatioFrameLayout {
    public <init>(android.content.Context, android.util.AttributeSet);
}
-keep class androidx.media3.exoplayer.hls.HlsMediaSource$Factory { <init>(...); }
-keep class androidx.media3.exoplayer.hls.** { *; }
-keep class androidx.media3.exoplayer.dash.DashMediaSource$Factory { <init>(...); }
-keep class androidx.media3.datasource.okhttp.OkHttpDataSource$Factory { <init>(...); }
-keep class androidx.media3.extractor.ts.** { *; }
-keep class androidx.media3.extractor.text.** { *; }
-keep class androidx.media3.extractor.mkv.** { *; }
-keep class androidx.media3.common.audio.** { *; }
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-keep class org.jellyfin.media3.decoder.ffmpeg.** { *; }
-dontwarn androidx.media3.**

# OkHttp & Okio optional TLS/platform backends
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Kotlin Coroutines & DataStore
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keep class androidx.datastore.** { *; }
-dontwarn kotlinx.coroutines.**

# Keep safe package access boundaries for 32-bit Android TV / Projector ART runtimes (avoids IllegalAccessError/VerifyError)
-keep class androidx.tvprovider.** { *; }
-dontwarn androidx.tvprovider.**

# Strip debug/verbose/info logs in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
