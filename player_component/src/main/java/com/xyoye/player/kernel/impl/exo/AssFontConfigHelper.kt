package com.xyoye.player.kernel.impl.exo

import android.content.Context
import android.system.Os
import com.xyoye.common_component.utils.PathHelper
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

    private val JP_SANS_FALLBACKS = listOf(
        "Noto Sans CJK JP",
        "Noto Sans CJK SC",
        "Droid Sans Fallback",
        "Roboto"
    )

    private val JP_SERIF_FALLBACKS = listOf(
        "Noto Serif CJK JP",
        "Noto Serif CJK SC",
        "Noto Sans CJK JP",
        "Noto Sans CJK SC",
        "Droid Sans Fallback"
    )

    private val SC_SANS_FALLBACKS = listOf(
        "Noto Sans CJK SC",
        "Noto Sans SC",
        "Noto Sans CJK JP",
        "Droid Sans Fallback",
        "Roboto"
    )

    private val SC_SERIF_FALLBACKS = listOf(
        "Noto Serif CJK SC",
        "Noto Serif CJK JP",
        "Noto Sans CJK SC",
        "Noto Sans CJK JP",
        "Droid Sans Fallback"
    )

    private val FAMILY_ALIASES: List<Pair<String, List<String>>> = listOf(
        "sans-serif" to JP_SANS_FALLBACKS,
        "serif" to JP_SERIF_FALLBACKS,
        "monospace" to listOf("Droid Sans Mono", "Noto Sans CJK JP", "Noto Sans CJK SC", "Droid Sans Fallback"),
        "MS Gothic" to JP_SANS_FALLBACKS,
        "MS PGothic" to JP_SANS_FALLBACKS,
        "MS UI Gothic" to JP_SANS_FALLBACKS,
        "MS Mincho" to JP_SERIF_FALLBACKS,
        "MS PMincho" to JP_SERIF_FALLBACKS,
        "Meiryo" to JP_SANS_FALLBACKS,
        "Yu Gothic" to JP_SANS_FALLBACKS,
        "Hiragino Kaku Gothic ProN" to JP_SANS_FALLBACKS,
        "SimHei" to SC_SANS_FALLBACKS,
        "Microsoft YaHei" to SC_SANS_FALLBACKS,
        "PingFang SC" to SC_SANS_FALLBACKS,
        "Source Han Sans" to SC_SANS_FALLBACKS,
        "Source Han Sans SC" to SC_SANS_FALLBACKS,
        "Noto Sans CJK SC" to SC_SANS_FALLBACKS,
        "SimSun" to SC_SERIF_FALLBACKS,
        "NSimSun" to SC_SERIF_FALLBACKS,
        "FangSong" to SC_SERIF_FALLBACKS,
        "KaiTi" to SC_SERIF_FALLBACKS,
        "Arial" to JP_SANS_FALLBACKS
    )

    @Synchronized
    fun ensureInitialized(context: Context) {
        runCatching {
            val rootDir = File(context.cacheDir, ROOT_DIR_NAME).apply { mkdirs() }
            val cacheDir = File(rootDir, CACHE_DIR_NAME).apply { mkdirs() }
            val confFile = File(rootDir, CONFIG_FILE_NAME)
            val fontDirs = resolveFontDirs(context)
            val xml = buildFontsConfigXml(cacheDir.absolutePath, fontDirs)
            if (!confFile.exists() || confFile.readText(Charsets.UTF_8) != xml) {
                confFile.writeText(xml, Charsets.UTF_8)
            }
            Os.setenv("FONTCONFIG_FILE", confFile.absolutePath, true)
            Os.setenv("FONTCONFIG_PATH", rootDir.absolutePath, true)
            Os.setenv("XDG_CACHE_HOME", rootDir.absolutePath, true)
        }
    }

    private fun resolveFontDirs(context: Context): List<String> {
        val dirs = LinkedHashSet<String>(DEFAULT_FONT_DIRS.size + 2)
        dirs.addAll(DEFAULT_FONT_DIRS)
        runCatching {
            val externalDir = File(PathHelper.getCachePath(), "fonts")
            if (externalDir.exists() || externalDir.mkdirs()) {
                dirs.add(externalDir.absolutePath)
            }
        }
        runCatching {
            val internalDir = File(context.filesDir, "mpv/fonts")
            if (internalDir.exists() || internalDir.mkdirs()) {
                dirs.add(internalDir.absolutePath)
            }
        }
        return dirs.toList()
    }

    fun buildFontsConfigXml(
        cacheDirPath: String,
        fontDirs: List<String> = DEFAULT_FONT_DIRS
    ): String {
        val sb = StringBuilder(2048)
        sb.append("<?xml version=\"1.0\"?>\n")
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
