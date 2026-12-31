# Keep JNI bridge classes and native methods intact under R8 minification
-keep class com.capson.app.nativebridge.** { *; }
-keepclassmembers class * {
    native <methods>;
}
