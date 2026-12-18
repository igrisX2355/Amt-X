# JNI exports and Rust callbacks refer to these exact classes/methods.
-keep class dev.amtx.platform.NativeBindings { *; }
-keep class dev.amtx.platform.NativeEngine { *; }
# The release smoke probe checks bundled tool lookup against the shrunk image.
-keep class dev.amtx.platform.DesktopToolLocator { *; }
-keep interface dev.amtx.platform.MtkProgressListener { *; }
-keepclassmembers class * implements dev.amtx.platform.MtkProgressListener {
    public void onProgress(long, long);
}

# Preserve runtime annotations and structural metadata used by Compose/Kotlin.
# SourceFile, SourceDebugExtension, LineNumberTable and local variable tables
# are deliberately omitted so ProGuard removes debugging attributes.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
