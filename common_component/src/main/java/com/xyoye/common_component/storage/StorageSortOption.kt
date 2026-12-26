package com.xyoye.common_component.storage

import com.xyoye.common_component.config.AppConfig
import com.xyoye.common_component.storage.file.StorageFile
import com.xyoye.common_component.utils.comparator.FileNameComparator
import com.xyoye.common_component.utils.comparator.FileSizeComparator
import com.xyoye.common_component.utils.comparator.FileTimeComparator
import com.xyoye.data_component.enums.MediaType
import com.xyoye.data_component.enums.StorageSort
import java.util.Date

data class StorageSortConfig(
    val sort: StorageSort,
    val asc: Boolean,
    val directoryFirst: Boolean
)

internal interface StorageSortStore {
    fun getGlobalSortType(): Int
    fun putGlobalSortType(value: Int)
    fun isGlobalAsc(): Boolean
    fun putGlobalAsc(value: Boolean)
    fun isGlobalDirectoryFirst(): Boolean
    fun putGlobalDirectoryFirst(value: Boolean)
    fun getPathMapRaw(): String
    fun putPathMapRaw(value: String)
}

private object AppConfigStorageSortStore : StorageSortStore {
    override fun getGlobalSortType(): Int = AppConfig.getStorageSortType()
    override fun putGlobalSortType(value: Int) = AppConfig.putStorageSortType(value)
    override fun isGlobalAsc(): Boolean = AppConfig.isStorageSortAsc()
    override fun putGlobalAsc(value: Boolean) = AppConfig.putStorageSortAsc(value)
    override fun isGlobalDirectoryFirst(): Boolean = AppConfig.isStorageSortDirectoryFirst()
    override fun putGlobalDirectoryFirst(value: Boolean) =
        AppConfig.putStorageSortDirectoryFirst(value)

    override fun getPathMapRaw(): String = AppConfig.getStorageSortPathMap().orEmpty()
    override fun putPathMapRaw(value: String) = AppConfig.putStorageSortPathMap(value)
}

/**
 * Created by xyoye on 2023/3/31.
 */

object StorageSortOption {

    internal const val MAX_SAVED_PATHS = 500

    private var store: StorageSortStore = AppConfigStorageSortStore
    private var cachedRaw: String? = null
    private var cachedPathMap: LinkedHashMap<String, StorageSortConfig>? = null

    @Synchronized
    internal fun setStoreForTest(customStore: StorageSortStore) {
        store = customStore
        cachedRaw = null
        cachedPathMap = null
    }

    @Synchronized
    internal fun resetStore() {
        store = AppConfigStorageSortStore
        cachedRaw = null
        cachedPathMap = null
    }

    fun buildPathKey(storage: Storage, directory: StorageFile?): String {
        val rootUriText = storage.rootUri.toString().trim().trimEnd('/')
        var isRoot = directory == null ||
            directory.isRootFile() ||
            directory.fileUrl().trim().trimEnd('/') == rootUriText
        if (!isRoot && directory != null && storage.library.mediaType == MediaType.WEBDAV_SERVER) {
            val rootPath = storage.rootUri.path?.trim()?.trimEnd('/').orEmpty().ifEmpty { "/" }
            val dirPath = directory.filePath().trim().trimEnd('/').ifEmpty { "/" }
            if (dirPath == rootPath) {
                isRoot = true
            }
        }
        return buildPathKey(
            mediaTypeValue = storage.library.mediaType.value,
            libraryUrl = storage.library.url,
            directoryPath = directory?.filePath(),
            isRoot = isRoot
        )
    }

    fun buildPathKey(
        mediaTypeValue: String,
        libraryUrl: String,
        directoryPath: String?,
        isRoot: Boolean
    ): String {
        val normalizedLib = libraryUrl.trim().trimEnd('/')
        val normalizedPath = if (isRoot) {
            "/"
        } else {
            directoryPath?.trim()?.trimEnd('/').orEmpty().ifEmpty { "/" }
        }
        return "$mediaTypeValue|$normalizedLib|$normalizedPath"
    }

    @Synchronized
    fun getConfig(pathKey: String? = null): StorageSortConfig {
        if (!pathKey.isNullOrEmpty()) {
            loadPathMap()[pathKey]?.let { return it }
        }
        return getGlobalConfig()
    }

    fun getSort(pathKey: String? = null): StorageSort {
        return getConfig(pathKey).sort
    }

    @Synchronized
    fun setSort(sort: StorageSort, pathKey: String? = null): Boolean {
        if (pathKey.isNullOrEmpty()) {
            store.putGlobalSortType(sort.value)
        } else {
            val current = getConfig(pathKey)
            savePathConfig(pathKey, current.copy(sort = sort))
        }
        return true
    }

    fun isAsc(pathKey: String? = null): Boolean {
        return getConfig(pathKey).asc
    }

    @Synchronized
    fun changeAsc(pathKey: String? = null): Boolean {
        if (pathKey.isNullOrEmpty()) {
            store.putGlobalAsc(!store.isGlobalAsc())
        } else {
            val current = getConfig(pathKey)
            savePathConfig(pathKey, current.copy(asc = !current.asc))
        }
        return true
    }

    fun isDirectoryFirst(pathKey: String? = null): Boolean {
        return getConfig(pathKey).directoryFirst
    }

    @Synchronized
    fun changeDirectoryFirst(pathKey: String? = null): Boolean {
        if (pathKey.isNullOrEmpty()) {
            store.putGlobalDirectoryFirst(!store.isGlobalDirectoryFirst())
        } else {
            val current = getConfig(pathKey)
            savePathConfig(pathKey, current.copy(directoryFirst = !current.directoryFirst))
        }
        return true
    }

    fun comparator(storage: Storage, directory: StorageFile?): Comparator<StorageFile> {
        return comparator(buildPathKey(storage, directory))
    }

    fun comparator(pathKey: String? = null): Comparator<StorageFile> {
        val config = getConfig(pathKey)
        return when (config.sort) {
            StorageSort.NAME -> FileNameComparator(
                getName = { it.fileName() },
                isDirectory = { it.isDirectory() },
                config.asc,
                config.directoryFirst
            )

            StorageSort.SIZE -> FileSizeComparator(
                getName = { it.fileName() },
                getSize = { it.fileLength() },
                isDirectory = { it.isDirectory() },
                config.asc,
                config.directoryFirst
            )

            StorageSort.MODIFIED_TIME -> FileTimeComparator(
                getName = { it.fileName() },
                getTime = { Date(it.fileModifiedTime()) },
                isDirectory = { it.isDirectory() },
                asc = config.asc,
                directoryFirst = config.directoryFirst
            )
        }
    }

    private fun getGlobalConfig(): StorageSortConfig {
        return StorageSortConfig(
            sort = StorageSort.formValue(store.getGlobalSortType()),
            asc = store.isGlobalAsc(),
            directoryFirst = store.isGlobalDirectoryFirst()
        )
    }

    private fun loadPathMap(): LinkedHashMap<String, StorageSortConfig> {
        val raw = store.getPathMapRaw()
        val existing = cachedPathMap
        if (existing != null && cachedRaw == raw) {
            return existing
        }
        val decoded = decodePathMap(raw)
        cachedRaw = raw
        cachedPathMap = decoded
        return decoded
    }

    private fun savePathConfig(pathKey: String, config: StorageSortConfig) {
        val map = loadPathMap()
        // Re-insert to keep most recently updated entries at the tail for LRU trimming.
        map.remove(pathKey)
        map[pathKey] = config
        while (map.size > MAX_SAVED_PATHS) {
            val eldestKey = map.entries.firstOrNull()?.key ?: break
            map.remove(eldestKey)
        }
        val encoded = encodePathMap(map)
        cachedRaw = encoded
        store.putPathMapRaw(encoded)
    }

    internal fun encodePathMap(map: Map<String, StorageSortConfig>): String {
        if (map.isEmpty()) {
            return ""
        }
        return map.entries.joinToString("\n") { (key, config) ->
            val ascFlag = if (config.asc) 1 else 0
            val dirFlag = if (config.directoryFirst) 1 else 0
            "${escapeKey(key)}\t${config.sort.value},$ascFlag,$dirFlag"
        }
    }

    internal fun decodePathMap(raw: String): LinkedHashMap<String, StorageSortConfig> {
        val result = LinkedHashMap<String, StorageSortConfig>()
        if (raw.isEmpty()) {
            return result
        }
        for (line in raw.split('\n')) {
            val tabIndex = line.indexOf('\t')
            if (tabIndex <= 0 || tabIndex >= line.lastIndex) {
                continue
            }
            val key = unescapeKey(line.substring(0, tabIndex))
            val parts = line.substring(tabIndex + 1).split(',')
            if (parts.size != 3) {
                continue
            }
            val sortValue = parts[0].toIntOrNull() ?: continue
            val ascValue = parts[1].toIntOrNull() ?: continue
            val dirValue = parts[2].toIntOrNull() ?: continue
            result[key] = StorageSortConfig(
                sort = StorageSort.formValue(sortValue),
                asc = ascValue != 0,
                directoryFirst = dirValue != 0
            )
        }
        return result
    }

    private fun escapeKey(key: String): String {
        val sb = StringBuilder(key.length)
        for (ch in key) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun unescapeKey(escaped: String): String {
        val sb = StringBuilder(escaped.length)
        var i = 0
        while (i < escaped.length) {
            val ch = escaped[i]
            if (ch == '\\' && i + 1 < escaped.length) {
                when (escaped[i + 1]) {
                    '\\' -> sb.append('\\')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> sb.append(escaped[i + 1])
                }
                i += 2
            } else {
                sb.append(ch)
                i += 1
            }
        }
        return sb.toString()
    }
}