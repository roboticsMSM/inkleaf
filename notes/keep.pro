# What R8 must not strip. Present because of libs.txt: the libraries are mostly code never used.
-dontobfuscate
-dontoptimize
-ignorewarnings
-dontwarn **
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
# Our own code, as written.
-keep class com.inkleaf.notes.** { *; }
# The handwriting library builds much of itself by name.
-keep class com.google.mlkit.** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
-keep class * extends androidx.work.ListenableWorker { *; }
-keep class * extends androidx.work.InputMerger { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-keepclasseswithmembers class * { native <methods>; }
# The translator, for the same reasons.
-keep class com.google.android.gms.internal.mlkit_translate** { *; }
-keepclassmembers class * extends com.google.android.gms.internal.mlkit_vision_digital_ink_common.zzbz { <fields>; }
# Its internals look up enum values and message fields by name (seen failing on the tablet, 2026-12-13).
-keep class com.google.android.gms.internal.mlkit_vision_digital_ink** { *; }
-keepclassmembers enum * { public static **[] values(); public static ** valueOf(java.lang.String); }
