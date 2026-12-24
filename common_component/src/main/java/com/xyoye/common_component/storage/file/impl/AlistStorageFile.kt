package com.xyoye.common_component.storage.file.impl

import android.net.Uri
import com.xyoye.common_component.extension.resourceType
import com.xyoye.common_component.storage.file.AbstractStorageFile
import com.xyoye.common_component.storage.file.StorageFile
import com.xyoye.common_component.storage.impl.AlistStorage
import com.xyoye.data_component.data.alist.AlistFileData
import com.xyoye.data_component.enums.ResourceType
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Created by xyoye on 2024/1/20.
 */

class AlistStorageFile(
    private val parentPath: String,
    private val fileData: AlistFileData,
    storage: AlistStorage
) : AbstractStorageFile(storage) {

    private val mModifiedTime: Long by lazy {
        parseAlistModifiedTime(fileData.modified)
    }

    override fun getRealFile(): Any {
        return fileData
    }

    override fun filePath(): String {
        val uriBuilder = Uri.Builder().encodedPath(parentPath)
        if (fileName().startsWith(File.separator)) {
            uriBuilder.encodedPath(fileName())
        } else {
            uriBuilder.appendEncodedPath(fileName())
        }
        return uriBuilder.build().toString()
    }

    override fun fileUrl(): String {
        return filePath()
    }

    override fun fileCover(): String? {
        if (isDirectory()) {
            return null
        }

        val cover = super.fileCover()
        if (cover?.isNotEmpty() == true) {
            return cover
        }

        if (fileData.thumb.resourceType() == ResourceType.URL) {
            return fileData.thumb
        }

        return null
    }

    override fun isDirectory(): Boolean {
        return fileData.isDirectory
    }

    override fun fileName(): String {
        return fileData.name
    }

    override fun fileLength(): Long {
        return fileData.size
    }

    override fun fileModifiedTime(): Long {
        return mModifiedTime
    }

    override fun clone(): StorageFile {
        return AlistStorageFile(
            parentPath, fileData, storage as AlistStorage
        ).also {
            it.playHistory = playHistory
        }
    }

    companion object {
        private val FRACTIONAL_REGEX = Regex("""^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2})\.(\d+)(.*)$""")
        private val TZ_COLON_REGEX = Regex("""([+-]\d{2}):(\d{2})$""")

        /**
         * API-21-compatible ISO-8601 timestamp parser for Alist `modified` strings
         * (supports `Z`, `+08:00`, `+0800`, and fractional seconds).
         */
        internal fun parseAlistModifiedTime(raw: String): Long {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                return 0L
            }

            // Normalize fractional seconds to 3-digit milliseconds (or remove if absent)
            var hasMillis = false
            var normalized = trimmed
            val fracMatch = FRACTIONAL_REGEX.matchEntire(trimmed)
            if (fracMatch != null) {
                val base = fracMatch.groupValues[1]
                val frac = fracMatch.groupValues[2].padEnd(3, '0').take(3)
                val tz = fracMatch.groupValues[3]
                normalized = "$base.$frac$tz"
                hasMillis = true
            }

            // Normalize timezone for SimpleDateFormat's `Z` pattern (API 21 compatible)
            normalized = when {
                normalized.endsWith("Z", ignoreCase = true) -> {
                    normalized.dropLast(1) + "+0000"
                }

                TZ_COLON_REGEX.containsMatchIn(normalized) -> {
                    normalized.replace(TZ_COLON_REGEX, "$1$2")
                }

                else -> normalized
            }

            val pattern = if (hasMillis) {
                "yyyy-MM-dd'T'HH:mm:ss.SSSZ"
            } else {
                "yyyy-MM-dd'T'HH:mm:ssZ"
            }

            return try {
                SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                }.parse(normalized)?.time ?: 0L
            } catch (_: Exception) {
                0L
            }
        }
    }
}