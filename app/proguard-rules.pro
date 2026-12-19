# Veyra VPN Release R8 / ProGuard Configuration

# Keep Moshi reflection models (VPN feed, GitHub Releases, Licensing API)
-keep class com.example.data.api.** { *; }
-keep class com.khalil4ever.veyravpn.license.** { *; }
-keep class com.khalil4ever.veyravpn.update.** { *; }

# Keep Kotlin metadata for moshi-kotlin reflection adapter
-keep class kotlin.Metadata { *; }
-keepclassmembers class * {
    @com.squareup.moshi.Json <fields>;
}

# Retrofit & OkHttp
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn retrofit2.**
-dontwarn javax.annotation.**

# JSch SSH tunneling (preserved from ZedVPN)
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**
-dontwarn org.ietf.jgss.**
-dontwarn org.bouncycastle.**

# Strip verbose debug/info logging in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
}
