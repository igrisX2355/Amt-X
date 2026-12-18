# JNI exports refer to these exact symbols.
-keep class dev.amtx.platform.NativeBindings { *; }


# Rust invokes this progress callback by its exact JVM name/signature.
-keep interface dev.amtx.platform.MtkProgressListener { *; }
-keepclassmembers class * implements dev.amtx.platform.MtkProgressListener {
    public void onProgress(long, long);
}

# Rust calls these permission-gated Android USB Host callbacks by JVM signature.
-keep class dev.amtx.platform.AndroidMtkUsbTransport { *; }
