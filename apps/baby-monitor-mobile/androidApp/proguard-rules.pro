# Release shrinking with R8. Libraries ship their own keep rules; these cover the rest.

# Keep line numbers in crash reports; Play deobfuscates them with the uploaded mapping file.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# libwebrtc calls back into Java from native code by name (@CalledByNative) and ships no consumer rules.
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# libwebrtc's JNI_OnLoad looks up its jni_zero registration classes by name; without these the native library
# aborts on load in release builds (ClassNotFoundException: org.jni_zero.JniInit).
-keep class org.jni_zero.** { *; }
-dontwarn org.jni_zero.**

# LiteRT (YAMNet cry detection): its JNI code calls back into the Java API by name. The classes are small, so keep
# them whole; the optional GPU delegate isn't bundled.
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**
