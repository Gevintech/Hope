# PDFBox brings its own rule for the classes it creates by reflection. It also mentions an optional
# JPEG 2000 decoder that isn't part of the app, and parts of Bouncy Castle that only servers use.
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
