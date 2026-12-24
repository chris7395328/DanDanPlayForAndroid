package com.xyoye.common_component.storage.file.impl

import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.xyoye.common_component.extension.DocumentFileInfo
import com.xyoye.common_component.extension.fileMetadata
import com.xyoye.common_component.storage.file.AbstractStorageFile
import com.xyoye.common_component.storage.file.StorageFile
import com.xyoye.common_component.storage.impl.DocumentFileStorage

/**
 * Created by xyoye on 2022/12/29
 */

class DocumentStorageFile(
    private val documentFile: DocumentFile,
    storage: DocumentFileStorage,
    fileMetadata: DocumentFileInfo? = null
) : AbstractStorageFile(storage) {

    //查询文件名、文件类型与修改时间
    //自定义只查询一次，避免多次访问 ContentResolver
    private val mFileMetadata = fileMetadata
        ?: documentFile.fileMetadata()

    private val mFileLength = documentFile.length()

    override fun getRealFile(): Any {
        return documentFile
    }

    override fun filePath(): String {
        return documentFile.uri.encodedPath ?: ""
    }

    override fun fileUrl(): String {
        return documentFile.uri.toString()
    }

    override fun fileCover(): String? {
        if (isDirectory()) {
            return null
        }

        val cover = super.fileCover()
        if (cover?.isNotEmpty() == true) {
            return cover
        }

        return fileUrl()
    }

    override fun storagePath(): String {
        return fileUrl()
    }

    override fun isDirectory(): Boolean {
        return mFileMetadata.mimeType == DocumentsContract.Document.MIME_TYPE_DIR
    }

    override fun fileName(): String {
        return mFileMetadata.fileName
    }

    override fun fileLength(): Long {
        return mFileLength
    }

    override fun fileModifiedTime(): Long {
        return mFileMetadata.lastModified
    }

    override fun canRead(): Boolean {
        return documentFile.canRead()
    }

    override fun clone(): StorageFile {
        return DocumentStorageFile(
            documentFile,
            storage as DocumentFileStorage,
            mFileMetadata
        ).also { it.playHistory = playHistory }
    }
}