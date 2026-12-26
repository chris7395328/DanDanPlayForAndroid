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

-keep class dev.jdtech.mpv.MPVLib { *; }
-keep class dev.jdtech.mpv.MPVLib$* { *; }
-keep class dev.jdtech.mpv.MpvException { <init>(int, java.lang.String); }
-keep class dev.jdtech.mpv.internal.ProtocolAdapter { *; }
-keep class dev.jdtech.mpv.internal.StreamAdapter { *; }
-keep class com.google.android.exoplayer2.ext.ffmpeg.** { *; }
-keep class io.github.peerless2012.ass.** { *; }
-keep class com.kuaishou.akdanmaku.** { *; }
-keep class com.badlogic.ashley.** { *; }
-keep class com.badlogic.gdx.** { *; }
