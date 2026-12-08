# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Keep sherpa-onnx JNI classes and config fields for Kokoro-82M & Piper VITS offline inference
-keep class com.k2fsa.sherpa.onnx.** { *; }

# Keep tts-edge-java voice beans & WebSocket protocol classes
-keep class io.github.whitemagic2014.** { *; }

# Keep Start.io (StartApp) In-App Ads SDK & TrueNet classes and attributes
-keep class com.startapp.** { *; }
-keep class com.truenet.** { *; }
-keepattributes Exceptions, InnerClasses, Signature, Deprecated, SourceFile, LineNumberTable, *Annotation*, EnclosingMethod
-dontwarn android.webkit.JavascriptInterface
-dontwarn com.startapp.**
-dontwarn org.jetbrains.annotations.**

# Keep Microsoft ONNX Runtime Java/JNI classes for Local AI Assistant inference
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

