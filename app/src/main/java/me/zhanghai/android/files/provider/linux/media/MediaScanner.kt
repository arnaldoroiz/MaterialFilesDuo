/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.linux.media

import android.media.MediaScannerConnection
import android.mtp.MtpConstants
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java8.nio.channels.FileChannel
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.contentResolver
import me.zhanghai.android.files.hiddenapi.RestrictedHiddenApi
import me.zhanghai.android.files.provider.common.DelegateFileChannel
import me.zhanghai.android.files.provider.root.isRunningAsRoot
import me.zhanghai.android.files.util.lazyReflectedMethod
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/*
 * @see com.android.internal.content.FileSystemProvider
 * @see com.android.providers.media.scan.ModernMediaScanner.java
 */
object MediaScanner {
    fun hasIndexedMedia(directory: File): Boolean = indexedMediaPaths(directory).isNotEmpty()

    /** Reconcile existing gallery entries after a directory receives .nomedia. */
    fun rescanHiddenDirectory(directory: File): Boolean {
        if (isRunningAsRoot) return true
        val canonicalDirectory = directory.canonicalFile
        if (!File(canonicalDirectory, MediaStore.MEDIA_IGNORE_FILENAME).isFile) {
            throw IOException("Missing .nomedia in $canonicalDirectory")
        }
        // MediaProvider's scan_file call finishes before it returns. A fire-and-forget
        // MediaScannerConnection scan can leave old gallery entries in place when we
        // record the folder as refreshed before the scan has actually finished.
        scanAndWait(canonicalDirectory)
        if (indexedMediaPaths(canonicalDirectory).isEmpty()) return true
        // Some providers do not reconcile old rows on a directory scan. Request a
        // synchronous scan of only those old rows, without touching the real files.
        indexedMediaPaths(canonicalDirectory).forEach { path -> scanAndWait(File(path)) }
        return indexedMediaPaths(canonicalDirectory).isEmpty()
    }

    private fun scanAndWait(file: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                contentResolver.call(MediaStore.AUTHORITY, "scan_file", file.path, null)
                return
            } catch (_: UnsupportedOperationException) {
                // Some device providers do not expose the synchronous call.
            }
        }
        val completed = CountDownLatch(1)
        MediaScannerConnection.scanFile(application, arrayOf(file.path), null) { _, _ ->
            completed.countDown()
        }
        if (!completed.await(20, TimeUnit.SECONDS)) {
            throw IOException("Media scan timed out for $file")
        }
    }

    private fun indexedMediaPaths(directory: File): List<String> {
        val prefix = directory.canonicalPath.trimEnd('/') + "/"
        val volume = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.VOLUME_EXTERNAL
        } else {
            "external"
        }
        val column = MediaStore.MediaColumns.DATA
        val mediaType = MediaStore.Files.FileColumns.MEDIA_TYPE
        val selection = "$column LIKE ? AND $mediaType IN (?, ?, ?)"
        val arguments = arrayOf(
            "$prefix%",
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString()
        )
        val paths = mutableListOf<String>()
        val cursor = contentResolver.query(
            MediaStore.Files.getContentUri(volume), arrayOf(column), selection, arguments, null
        ) ?: throw IOException("MediaStore query returned no cursor")
        cursor.use {
            val index = cursor.getColumnIndexOrThrow(column)
            while (cursor.moveToNext()) {
                val path = cursor.getString(index) ?: continue
                // LIKE treats % and _ in a folder name as wildcards; verify the real prefix.
                if (path.startsWith(prefix)) paths += path
            }
        }
        return paths
    }

    fun scan(file: File, isDeleted: Boolean = false) {
        if (isRunningAsRoot) {
            return
        }
        MediaScannerConnection.scanFile(application, arrayOf(file.path), null) { _, _ ->
            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && isDeleted) {
                // ModernMediaScanner has a bug on Android 10 that may prevent it from removing
                // certain files after their deletion. This has been fixed on Android 11 by
                // https://android.googlesource.com/platform/packages/providers/MediaProvider/+/637d133d90f49dd18bda5de219184bfa9d6c2deb
                // , but we still have to work around it for Android 10 by always trying to delete
                // the MediaStore entry ourselves.
                deleteMediaStoreEntryAsync(file)
            }
        }
    }

    @get:RequiresApi(Build.VERSION_CODES.Q)
    private val deleteMediaStoreEntryHandler by lazy {
        val thread = HandlerThread("DeleteMediaStoreEntry")
        thread.start()
        Handler(thread.looper)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun deleteMediaStoreEntryAsync(file: File) {
        deleteMediaStoreEntryHandler.post {
            try {
                deleteMediaStoreEntrySync(file)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    @RestrictedHiddenApi
    @get:RequiresApi(Build.VERSION_CODES.Q)
    private val mediaStoreGetVolumeName by lazyReflectedMethod(
        MediaStore::class.java, "getVolumeName", File::class.java
    )

    // @see com.android.providers.media.scan.ModernMediaScanner.reconcileAndClean
    // @see https://android.googlesource.com/platform/packages/providers/MediaProvider/+/android10-release/src/com/android/providers/media/scan/ModernMediaScanner.java
    // @see https://android.googlesource.com/platform/packages/providers/MediaProvider/+/android11-release/src/com/android/providers/media/scan/ModernMediaScanner.java
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun deleteMediaStoreEntrySync(file: File) {
        val file = file.canonicalFile
        val volumeName = mediaStoreGetVolumeName.invoke(null, file) as String
        val uri = MediaStore.Files.getContentUri(volumeName)
            .buildUpon()
            .appendQueryParameter("includePending", "1")
            .appendQueryParameter("deletedata", "false")
            .build()
        @Suppress("DEPRECATION")
        val where = "ifnull(format, ${MtpConstants.FORMAT_UNDEFINED}) != ${
            MtpConstants.FORMAT_ABSTRACT_AV_PLAYLIST} AND ${MediaStore.Files.FileColumns.DATA} = ?"
        val selectionArgs = arrayOf(file.absolutePath)
        contentResolver.delete(uri, where, selectionArgs)
    }

    fun createScanOnCloseFileChannel(fileChannel: FileChannel, file: File): FileChannel =
        if (isRunningAsRoot) {
            fileChannel
        } else {
            object : DelegateFileChannel(fileChannel) {
                @Throws(IOException::class)
                override fun implCloseChannel() {
                    super.implCloseChannel()

                    scan(file)
                }
            }
        }
}
