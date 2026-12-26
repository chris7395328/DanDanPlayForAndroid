package com.xyoye.player.kernel.impl.exo

import android.content.Context
import android.system.Os
import java.io.File

/**
 * Configures a writable Fontconfig cache directory and Android CJK/Japanese fallback aliases
 * for libass so missing embedded fonts degrade cleanly with accurate metrics and faster startup.
 */
internal object AssFontConfigHelper {

    private const val ROOT_DIR_NAME = "libass_fontconfig"
    private const val CACHE_DIR_NAME = "cache"
    private const val CONFIG_FILE_NAME = "fonts.conf"

    val DEFAULT_FONT_DIRS: List<String> = listOf(
        "/system/fonts",
        "/product/fonts",
        "/system_ext/fonts",
        "/vendor/fonts"
    )

    private val SANS_FALLBACKS = listOf(
        "Noto Sans CJK JP",
        "Noto Sans CJK SC",
        "Droid Sans Fallback",
        "Roboto"
    )

    private val SERIF_FALLBACKS = listOf(
        "Noto Serif CJK JP",
        "Noto Serif CJK SC",
        "Noto Sans CJK JP",
        "Noto Sans CJK SC",
        "Droid Sans Fallback"
    )

    private val FAMILY_ALIASES: List<Pair<String, List<String>>> = listOf(
        "sans-serif" to SANS_FALLBACKS,
        "serif" to SERIF_FALLBACKS,
        "monospace" to listOf("Droid Sans Mono", "Noto Sans CJK JP", "Noto Sans CJK SC", "Droid Sans Fallback"),
        "MS Gothic" to SANS_FALLBACKS,
        "MS PGothic" to SANS_FALLBACKS,
        "MS UI Gothic" to SANS_FALLBACKS,
        "MS Mincho" to SERIF_FALLBACKS,
        "MS PMincho" to SERIF_FALLBACKS,
        "Meiryo" to SANS_FALLBACKS,
        "Yu Gothic" to SANS_FALLBACKS,
        "Hiragino Kaku Gothic ProN" to SANS_FALLBACKS,
        "SimHei" to SANS_FALLBACKS,
        "Microsoft YaHei" to SANS_FALLBACKS,
        "SimSun" to SERIF_FALLBACKS,
        "NSimSun" to SERIF_FALLBACKS,
        "FangSong" to SERIF_FALLBACKS,
        "KaiTi" to SERIF_FALLBACKS,
        "PingFang SC" to SANS_FALLBACKS,
        "Arial" to SANS_FALLBACKS
    )

    @Volatile
    private var initialized = false

    @Synchronized
    fun ensureInitialized(context: Context) {
        if (initialized) {
            return
        }
        runCatching {
            val rootDir = File(context.cacheDir, ROOT_DIR_NAME).apply { mkdirs() }
            val cacheDir = File(rootDir, CACHE_DIR_NAME).apply { mkdirs() }
            val confFile = File(rootDir, CONFIG_FILE_NAME)
            val xml = buildFontsConfigXml(cacheDir.absolutePath)
            if (!confFile.exists() || confFile.readText(Charsets.UTF_8) != xml) {
                confFile.writeText(xml, Charsets.UTF_8)
            }
            Os.setenv("FONTCONFIG_FILE", confFile.absolutePath, true)
            Os.setenv("XDG_CACHE_HOME", rootDir.absolutePath, true)
            initialized = true
        }
    }

    fun buildFontsConfigXml(
        cacheDirPath: String,
        fontDirs: List<String> = DEFAULT_FONT_DIRS
    ): String {
        val sb = StringBuilder(2048)
        sb.append("<?xml version=\"1.0\"?>\n")
        sb.append("<!DOCTYPE fontconfig SYSTEM \"fonts.dtd\">\n")
        sb.append("<fontconfig>\n")
        for (dir in fontDirs) {
            sb.append("  <dir>").append(escapeXml(dir)).append("</dir>\n")
        }
        sb.append("  <cachedir>").append(escapeXml(cacheDirPath)).append("</cachedir>\n")
        for ((family, prefers) in FAMILY_ALIASES) {
            sb.append("  <alias>\n")
            sb.append("    <family>").append(escapeXml(family)).append("</family>\n")
            sb.append("    <prefer>\n")
            for (prefer in prefers) {
                sb.append("      <family>").append(escapeXml(prefer)).append("</family>\n")
            }
            sb.append("    </prefer>\n")
            sb.append("  </alias>\n")
        }
        sb.append("</fontconfig>\n")
        return sb.toString()
    }

    private fun escapeXml(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
