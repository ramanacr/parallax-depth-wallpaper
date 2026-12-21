# Keep the wallpaper service and activity (referenced from the manifest).
-keep class com.ramanacr.parallaxdepth.ParallaxWallpaperService { *; }
-keep class com.ramanacr.parallaxdepth.MainActivity { *; }

# TensorFlow Lite (depth model): JNI looks these up by name.
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.gpu.**
