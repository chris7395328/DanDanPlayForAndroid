package com.xyoye.common_component.storage

import com.xyoye.common_component.storage.file.StorageFile
import com.xyoye.common_component.storage.file.impl.AlistStorageFile
import com.xyoye.common_component.utils.comparator.FileTimeComparator
import com.xyoye.data_component.entity.PlayHistoryEntity
import com.xyoye.data_component.enums.StorageSort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class StorageSortModifiedTimeTest {

    private class FakeStorageFile(
        private val name: String,
        private val isDir: Boolean,
        private val modifiedMs: Long
    ) : StorageFile {
        override var storage: Storage
            get() = throw UnsupportedOperationException()
            set(_) = throw UnsupportedOperationException()
        override var playHistory: PlayHistoryEntity? = null
        override fun filePath(): String = "/$name"
        override fun fileUrl(): String = "http://example.com/$name"
        override fun fileCover(): String? = null
        override fun storagePath(): String = "/$name"
        override fun isDirectory(): Boolean = isDir
        override fun isFile(): Boolean = !isDir
        override fun fileName(): String = name
        override fun fileLength(): Long = 0L
        override fun fileModifiedTime(): Long = modifiedMs
        override fun uniqueKey(): String = name
        override fun isRootFile(): Boolean = false
        override fun canRead(): Boolean = true
        override fun childFileCount(): Int = 0
        override fun <T> getFile(): T? = null
        override fun clone(): StorageFile = this
        override fun isVideoFile(): Boolean = !isDir
        override fun isStoragePathParent(childPath: String): Boolean = false
        override fun close() = Unit
        override fun videoDuration(): Long = 0L
    }

    @Test
    fun storageSortMapsModifiedTimeEnum() {
        assertEquals(StorageSort.NAME, StorageSort.formValue(0))
        assertEquals(StorageSort.SIZE, StorageSort.formValue(1))
        assertEquals(StorageSort.MODIFIED_TIME, StorageSort.formValue(2))
        assertEquals(StorageSort.NAME, StorageSort.formValue(99))
    }

    @Test
    fun fileTimeComparatorSortsAscDescAndRespectsDirectoryFirst() {
        val items = listOf(
            FakeStorageFile("ep02.mkv", isDir = false, modifiedMs = 2000L),
            FakeStorageFile("folder_old", isDir = true, modifiedMs = 1000L),
            FakeStorageFile("ep01.mkv", isDir = false, modifiedMs = 3000L),
            FakeStorageFile("ep03.mkv", isDir = false, modifiedMs = 2000L),
            FakeStorageFile("folder_new", isDir = true, modifiedMs = 5000L)
        )

        val ascDirFirst = items.sortedWith(
            FileTimeComparator(
                getName = { it.fileName() },
                getTime = { Date(it.fileModifiedTime()) },
                isDirectory = { it.isDirectory() },
                asc = true,
                directoryFirst = true
            )
        ).map { it.fileName() }
        assertEquals(listOf("folder_old", "folder_new", "ep02.mkv", "ep03.mkv", "ep01.mkv"), ascDirFirst)

        val descDirFirst = items.sortedWith(
            FileTimeComparator(
                getName = { it.fileName() },
                getTime = { Date(it.fileModifiedTime()) },
                isDirectory = { it.isDirectory() },
                asc = false,
                directoryFirst = true
            )
        ).map { it.fileName() }
        assertEquals(listOf("folder_new", "folder_old", "ep01.mkv", "ep03.mkv", "ep02.mkv"), descDirFirst)

        val descMixed = items.sortedWith(
            FileTimeComparator(
                getName = { it.fileName() },
                getTime = { Date(it.fileModifiedTime()) },
                isDirectory = { it.isDirectory() },
                asc = false,
                directoryFirst = false
            )
        ).map { it.fileName() }
        // directoryFirst=false places files before directories
        assertEquals(listOf("ep01.mkv", "ep03.mkv", "ep02.mkv", "folder_new", "folder_old"), descMixed)
    }

    @Test
    fun alistIso8601ParserHandlesCommonFormats() {
        val utcMillis = AlistStorageFile.parseAlistModifiedTime("2026-05-01T12:00:00Z")
        val offsetMillis = AlistStorageFile.parseAlistModifiedTime("2026-05-01T20:00:00+08:00")
        val fractionalMillis = AlistStorageFile.parseAlistModifiedTime("2026-05-01T12:00:00.250Z")
        val nanoMillis = AlistStorageFile.parseAlistModifiedTime("2026-05-01T12:00:00.250987654Z")

        assertTrue(utcMillis > 0L)
        assertEquals(utcMillis, offsetMillis)
        assertEquals(utcMillis + 250L, fractionalMillis)
        assertEquals(utcMillis + 250L, nanoMillis)

        assertEquals(0L, AlistStorageFile.parseAlistModifiedTime(""))
        assertEquals(0L, AlistStorageFile.parseAlistModifiedTime("invalid-date"))
    }

    private class InMemorySortStore : StorageSortStore {
        var sortType: Int = StorageSort.NAME.value
        var asc: Boolean = true
        var directoryFirst: Boolean = true
        var savedPathMapRaw: String = ""

        override fun getGlobalSortType(): Int = sortType
        override fun putGlobalSortType(value: Int) {
            sortType = value
        }

        override fun isGlobalAsc(): Boolean = asc
        override fun putGlobalAsc(value: Boolean) {
            asc = value
        }

        override fun isGlobalDirectoryFirst(): Boolean = directoryFirst
        override fun putGlobalDirectoryFirst(value: Boolean) {
            directoryFirst = value
        }

        override fun getPathMapRaw(): String = savedPathMapRaw
        override fun putPathMapRaw(value: String) {
            savedPathMapRaw = value
        }
    }

    @Test
    fun perPathSortOptionIsolatesDirectoriesAndFallsBackToGlobal() {
        val store = InMemorySortStore()
        StorageSortOption.setStoreForTest(store)
        try {
            val rootKey = StorageSortOption.buildPathKey(
                mediaTypeValue = "webdav_server",
                libraryUrl = "https://nas.example.com/dav/",
                directoryPath = null,
                isRoot = true
            )
            val rootAltKey = StorageSortOption.buildPathKey(
                mediaTypeValue = "webdav_server",
                libraryUrl = "https://nas.example.com/dav",
                directoryPath = "/dav/",
                isRoot = true
            )
            assertEquals(rootKey, rootAltKey)

            val animeKey = StorageSortOption.buildPathKey(
                mediaTypeValue = "webdav_server",
                libraryUrl = "https://nas.example.com/dav",
                directoryPath = "/dav/Anime/",
                isRoot = false
            )
            val moviesKey = StorageSortOption.buildPathKey(
                mediaTypeValue = "webdav_server",
                libraryUrl = "https://nas.example.com/dav",
                directoryPath = "/dav/Movies",
                isRoot = false
            )
            val untouchedKey = StorageSortOption.buildPathKey(
                mediaTypeValue = "webdav_server",
                libraryUrl = "https://nas.example.com/dav",
                directoryPath = "/dav/Other",
                isRoot = false
            )

            // Untouched inherits global default
            assertEquals(StorageSortConfig(StorageSort.NAME, true, true), StorageSortOption.getConfig(untouchedKey))

            // Configure anime folder independently
            StorageSortOption.setSort(StorageSort.MODIFIED_TIME, animeKey)
            StorageSortOption.changeAsc(animeKey)

            // Configure movies folder independently
            StorageSortOption.setSort(StorageSort.SIZE, moviesKey)
            StorageSortOption.changeDirectoryFirst(moviesKey)

            // Global default remains untouched
            assertEquals(StorageSortConfig(StorageSort.NAME, true, true), StorageSortOption.getConfig())
            assertEquals(StorageSortConfig(StorageSort.NAME, true, true), StorageSortOption.getConfig(untouchedKey))
            assertEquals(StorageSortConfig(StorageSort.MODIFIED_TIME, false, true), StorageSortOption.getConfig(animeKey))
            assertEquals(StorageSortConfig(StorageSort.SIZE, true, false), StorageSortOption.getConfig(moviesKey))

            // Reload via a fresh cache instance backed by the same serialized store string
            val raw = store.savedPathMapRaw
            val reloadedStore = InMemorySortStore().apply { savedPathMapRaw = raw }
            StorageSortOption.setStoreForTest(reloadedStore)
            assertEquals(StorageSortConfig(StorageSort.MODIFIED_TIME, false, true), StorageSortOption.getConfig(animeKey))
            assertEquals(StorageSortConfig(StorageSort.SIZE, true, false), StorageSortOption.getConfig(moviesKey))
            assertEquals(StorageSortConfig(StorageSort.NAME, true, true), StorageSortOption.getConfig(untouchedKey))
        } finally {
            StorageSortOption.resetStore()
        }
    }

    @Test
    fun perPathSortOptionRoundTripsSpecialCharsAndEnforcesLruCap() {
        val store = InMemorySortStore()
        StorageSortOption.setStoreForTest(store)
        try {
            val specialKey = "webdav_server|https://example.com/a\\b|/path\twith\nchars"
            StorageSortOption.setSort(StorageSort.MODIFIED_TIME, specialKey)
            StorageSortOption.changeAsc(specialKey)

            val decoded = StorageSortOption.decodePathMap(store.savedPathMapRaw)
            assertEquals(
                StorageSortConfig(StorageSort.MODIFIED_TIME, false, true),
                decoded[specialKey]
            )

            // Exceed MAX_SAVED_PATHS and verify oldest entry is evicted
            val firstKey = "webdav_server|https://example.com|/dir_0"
            StorageSortOption.setSort(StorageSort.SIZE, firstKey)
            for (i in 1..StorageSortOption.MAX_SAVED_PATHS) {
                StorageSortOption.setSort(
                    StorageSort.MODIFIED_TIME,
                    "webdav_server|https://example.com|/dir_$i"
                )
            }
            val afterCap = StorageSortOption.decodePathMap(store.savedPathMapRaw)
            assertEquals(StorageSortOption.MAX_SAVED_PATHS, afterCap.size)
            assertTrue(firstKey !in afterCap)
            assertTrue("webdav_server|https://example.com|/dir_${StorageSortOption.MAX_SAVED_PATHS}" in afterCap)
        } finally {
            StorageSortOption.resetStore()
        }
    }
}
