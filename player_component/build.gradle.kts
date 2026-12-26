import setup.moduleSetup

plugins {
    id("com.android.library")
    kotlin("android")
    kotlin("kapt")
}

moduleSetup()

val mpvNative by configurations.creating {
    isTransitive = false
}

val mpvJniLibsDir = file("$buildDir/generated/mpvJniLibs")

val extractMpvNativeLibs by tasks.registering(Sync::class) {
    from(mpvNative.elements.map { files ->
        files.map { zipTree(it.asFile) }
    }) {
        include("jni/arm64-v8a/*.so", "jni/armeabi-v7a/*.so")
        eachFile {
            path = path.removePrefix("jni/")
        }
        includeEmptyDirs = false
    }
    into(mpvJniLibsDir)
}

android {
    sourceSets {
        getByName("main") {
            jniLibs.srcDir("libs")
            jniLibs.srcDir(mpvJniLibsDir)
        }
    }
    namespace = "com.xyoye.player_component"
}

tasks.named("preBuild").configure {
    dependsOn(extractMpvNativeLibs)
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }.configureEach {
    dependsOn(extractMpvNativeLibs)
}

kapt {
    arguments {
        arg("AROUTER_MODULE_NAME", name)
    }
}

dependencies {

    implementation(project(":common_component"))
    implementation(project(":repository:panel_switch"))
    implementation(project(":repository:video_cache"))

    implementation(Dependencies.Github.keyboard_panel)

    implementation(Dependencies.Google.media3_exoplayer)
    implementation(Dependencies.Google.media3_dash)
    implementation(Dependencies.Google.media3_hls)
    implementation(Dependencies.Google.media3_smoothstreaming)
    implementation(Dependencies.Google.media3_rtmp)
    implementation(Dependencies.Google.media3_ui)
    implementation(Dependencies.Google.media3_effect)
    implementation(Dependencies.Google.media3_datasource)
    implementation(Dependencies.Ass.ass_media)
    implementation(Dependencies.Ass.ass_kt)
    implementation(Dependencies.Danmaku.akdanmaku)

    implementation(Dependencies.VLC.vlc)
    mpvNative(Dependencies.MPV.libmpv)

    kapt(Dependencies.Alibaba.arouter_compiler)
}
