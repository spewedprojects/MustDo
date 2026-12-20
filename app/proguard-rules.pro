# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Prevent obfuscation/shrinking of Widget classes, RemoteViewsService, and RemoteViewsFactory
-keep class com.gratus.mytodo.widget.** { *; }
-keep class * extends android.widget.RemoteViewsService { *; }
-keep class * implements android.widget.RemoteViewsService$RemoteViewsFactory { *; }

# Keep Room database entities, DAOs, and data models
-keep class com.gratus.mytodo.data.** { *; }
-keepclassmembers class com.gratus.mytodo.data.** { *; }

# Keep Activities
-keep class com.gratus.mytodo.AlarmActivity { *; }
-keep class com.gratus.mytodo.SnoozeActivity { *; }
-keep class com.gratus.mytodo.MainActivity { *; }

# Keep BroadcastReceivers and Services
-keep class com.gratus.mytodo.components.** { *; }
-keepclassmembers class com.gratus.mytodo.components.** { *; }
-keep class com.gratus.mytodo.components.AlarmState { *; }

# Keep MainViewModel and state flows
-keep class com.gratus.mytodo.ui.MainViewModel { *; }

# Keep annotations and generic signatures for reflection (Room / Moshi)
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep JNI native bridges and AI workers/DTOs for offline voice-to-task pipeline
-keep class com.gratus.mytodo.ai.nativebridge.** { *; }
-keepclassmembers class com.gratus.mytodo.ai.nativebridge.** {
    native <methods>;
}
-keep class com.gratus.mytodo.ai.download.ModelDownloadWorker { *; }
-keep class com.gratus.mytodo.ai.engine.**JsonAdapter { *; }
-keep class com.gratus.mytodo.ai.engine.ParsedVoiceTasksResponse { *; }
-keep class com.gratus.mytodo.ai.engine.ParsedVoiceTaskDto { *; }