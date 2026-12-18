# PdfBox loads parts of itself by name (filters, fonts, security handlers). Keep it whole.
-keep class com.tom_roush.** { *; }
-dontwarn com.tom_roush.**
# Optional JPEG 2000 decoder and BouncyCastle extras that PdfBox only uses when present.
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
-keep class org.bouncycastle.** { *; }
-dontwarn javax.naming.**
