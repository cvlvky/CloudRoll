# TDLib talks to Kotlin through JNI by class name.
-keep class org.drinkless.tdlib.** { *; }
-dontwarn dev.g000sha256.tdl.**
-dontwarn androidx.media3.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.checkerframework.**
-keep class androidx.compose.ui.text.android.AndroidLayoutApi34 { *; }
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
# jxl-coder (JPEG XL) calls into libjxl through JNI by class and method name.
-keep class com.awxkee.jxlcoder.** { *; }
-dontwarn com.awxkee.jxlcoder.**
# TensorFlow Lite (People) calls into its native library by class and method name.
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**
