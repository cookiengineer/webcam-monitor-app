# JSch loads its crypto implementation classes by name from configuration
# strings, so keep them if minification is enabled later.
-keep class com.jcraft.jsch.** { *; }
-keep class org.bouncycastle.** { *; }

# Optional desktop-only integrations that are never loaded on Android.
-dontwarn com.sun.jna.**
-dontwarn org.newsclub.net.unix.**
-dontwarn org.bouncycastle.**
