# Keep JNI entry points, native callbacks, and runtime reflection targets.
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# SDL Java/JNI bindings and callbacks inherited by both game hosts
-keep class org.libsdl.app.** { *; }
-keep class org.libsdl.app2.** { *; }
-keepclassmembers class app.com.tmlpocket.feature.game.GameHostActivity { *; }

# .NET 10 / 11 Android TLS proxy trust manager (resolved via JNI by CoreCLR crypto library)
-keep class net.dot.android.crypto.** { *; }

# App JNI bridges & native progress callback
-keep class app.com.tmlpocket.core.platform.AndroidBridge { *; }
-keep class app.com.tmlpocket.core.platform.NativeCoreClr { *; }
-keep class app.com.tmlpocket.feature.game.DiscordPresence { *; }
-keep class app.com.tmlpocket.feature.game.InlineControlName { *; }
-keep class app.com.tmlpocket.feature.installation.MobileTerrariaConverter { *; }
-keep interface app.com.tmlpocket.feature.installation.MobileTerrariaPackage$Progress { *; }
-keep class * implements app.com.tmlpocket.feature.installation.MobileTerrariaPackage$Progress {
    boolean update(java.lang.String, int, int);
}

# Optional Discord Social SDK & ReLinker reflection
-keep class com.discord.socialsdk.** { *; }
-dontwarn com.discord.socialsdk.**
-dontwarn com.getkeepsafe.relinker.**

# Optional codecs referenced dynamically by Apache Commons Compress
-dontwarn org.apache.commons.compress.**
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.objectweb.asm.**
-dontwarn javax.naming.**
