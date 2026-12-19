# libVLC calls back into these classes from native code by name. Keep them whole.
-keep class org.videolan.libvlc.** { *; }
-keep interface org.videolan.libvlc.** { *; }
-dontwarn org.videolan.**
