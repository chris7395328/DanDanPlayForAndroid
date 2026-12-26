package com.xyoye.common_component.source.factory

import com.xyoye.common_component.source.media.StorageVideoSource
import com.xyoye.common_component.storage.Storage
import com.xyoye.common_component.storage.StorageSortOption
import com.xyoye.common_component.storage.StorageSortStore
import com.xyoye.common_component.storage.file.StorageFile
import com.xyoye.data_component.entity.PlayHistoryEntity
import com.xyoye.data_component.enums.StorageSort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageVideoSourceFactoryTest {

    private class FakeStorageFile(
        private val name: String,
        private val isDir: Boolean = false,
        private val isVideo: Boolean = !isDir,
        private val length: Long = 0L,
        private val modifiedMs: Long = 0L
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
        override fun fileLength(): Long = length
        override fun fileModifiedTime(): Long = modifiedMs
        override fun uniqueKey(): String = name
        override fun isRootFile(): Boolean = false
        override fun canRead(): Boolean = true
        override fun childFileCount(): Int = 0
        override fun <T> getFile(): T? = null
        override fun clone(): StorageFile = this
        override fun isVideoFile(): Boolean = isVideo
        override fun isStoragePathParent(childPath: String): Boolean = false
        override fun close() = Unit
        override fun videoDuration(): Long = 0L
    }

    private class InMemorySortStore(
        var sortType: Int = StorageSort.NAME.value,
        var asc: Boolean = true,
        var directoryFirst: Boolean = true,
        var savedPathMapRaw: String = ""
    ) : StorageSortStore {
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
    fun videoSourcesAlwaysSortByFileNameAscendingRegardlessOfSortOption() {
        val store = InMemorySortStore(
            sortType = StorageSort.MODIFIED_TIME.value,
            asc = false,
            directoryFirst = true
        )
        StorageSortOption.setStoreForTest(store)
        try {
            val files = listOf(
                FakeStorageFile("ep10.mkv", length = 100L, modifiedMs = 3000L),
                FakeStorageFile("ep2.mkv", length = 300L, modifiedMs = 2000L),
                FakeStorageFile("ep1.mkv", length = 200L, modifiedMs = 1000L),
                FakeStorageFile(".hidden.mkv", length = 50L, modifiedMs = 4000L),
                FakeStorageFile("notes.txt", isVideo = false, length = 10L, modifiedMs = 5000L),
                FakeStorageFile("SubFolder", isDir = true, modifiedMs = 6000L)
            )

            // Under MODIFIED_TIME desc
            assertEquals(
                listOf("ep1.mkv", "ep2.mkv", "ep10.mkv"),
                StorageVideoSourceFactory.filterAndSortVideoSources(files, showHiddenFile = false)
                    .map { it.fileName() }
            )
            assertEquals(
                listOf("ep1.mkv", "ep2.mkv", "ep10.mkv", ".hidden.mkv"),
                StorageVideoSourceFactory.filterAndSortVideoSources(files, showHiddenFile = true)
                    .map { it.fileName() }
            )

            // Under NAME desc
            StorageSortOption.setSort(StorageSort.NAME)
            assertEquals(
                listOf("ep1.mkv", "ep2.mkv", "ep10.mkv"),
                StorageVideoSourceFactory.filterAndSortVideoSources(files, showHiddenFile = false)
                    .map { it.fileName() }
            )
            assertEquals(
                listOf("ep1.mkv", "ep2.mkv", "ep10.mkv", ".hidden.mkv"),
                StorageVideoSourceFactory.filterAndSortVideoSources(files, showHiddenFile = true)
                    .map { it.fileName() }
            )
        } finally {
            StorageSortOption.resetStore()
        }
    }

    @Test
    fun storageVideoSourcePrevNextFollowsAscendingFileNameOrder() {
        val ep3 = FakeStorageFile("ep3.mkv", modifiedMs = 3000L)
        val ep2 = FakeStorageFile("ep2.mkv", modifiedMs = 2000L)
        val ep1 = FakeStorageFile("ep1.mkv", modifiedMs = 1000L)
        val files = listOf(ep3, ep2, ep1)

        val videoSources = StorageVideoSourceFactory.filterAndSortVideoSources(
            files = files,
            showHiddenFile = false
        )
        val source = StorageVideoSource(
            playUrl = "http://example.com/ep2.mkv",
            file = ep2,
            videoSources = videoSources,
            danmu = null,
            subtitlePath = null,
            audioPath = null
        )

        assertEquals(3, source.getGroupSize())
        assertEquals(1, source.getGroupIndex())
        assertTrue(source.hasPreviousSource())
        assertTrue(source.hasNextSource())
        assertEquals("ep1.mkv", source.indexTitle(0))
        assertEquals("ep2.mkv", source.indexTitle(1))
        assertEquals("ep3.mkv", source.indexTitle(2))
    }
}
