# PDFBox references an optional JPEG2000 decoder and loads security handlers and filters reflectively.
-dontwarn com.gemalto.jp2.**
-keep class com.tom_roush.pdfbox.pdmodel.encryption.** { *; }
-keep class com.tom_roush.pdfbox.filter.** { *; }
-dontwarn org.bouncycastle.**
