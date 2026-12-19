package me.zhanghai.android.files.filejob

import java.io.File
import java.io.RandomAccessFile
import java.io.InputStream
import java8.nio.file.FileVisitResult
import java8.nio.file.Files
import java8.nio.file.Path
import java8.nio.file.SimpleFileVisitor
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.common.newOutputStream
import me.zhanghai.android.files.provider.common.deleteIfExists
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.exists
import me.zhanghai.android.files.provider.linux.isLinuxPath
import net.sf.sevenzipjbinding.ICryptoGetTextPassword
import net.sf.sevenzipjbinding.IOutCreateCallback
import net.sf.sevenzipjbinding.IOutItem7z
import net.sf.sevenzipjbinding.ISequentialInStream
import net.sf.sevenzipjbinding.SevenZip
import net.sf.sevenzipjbinding.impl.OutItemFactory
import net.sf.sevenzipjbinding.impl.RandomAccessFileOutStream

/** The existing libarchive writer does not support 7z encryption. */
internal object SevenZipEncryptedArchive {
    private data class Item(val source: Path, val name: String, val directory: Boolean,
        val size: Long, val modified: Long)

    fun create(sources: List<Path>, destination: Path, password: String?,
               headerEncryption: Boolean, onProgress: (Long) -> Unit) {
        val items = mutableListOf<Item>()
        for (source in sources) {
            Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    items += Item(dir, source.fileName.toString() + relative(source, dir), true,
                        0, attrs.lastModifiedTime().toMillis())
                    return FileVisitResult.CONTINUE
                }
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    items += Item(file, source.fileName.toString() + relative(source, file), false,
                        attrs.size(), attrs.lastModifiedTime().toMillis())
                    return FileVisitResult.CONTINUE
                }
            })
        }
        // For local destinations, keep the temporary archive on the same volume so that
        // publishing it needs a rename instead of another full copy through app cache.
        val localParent = if (destination.isLinuxPath) destination.toFile().parentFile else null
        val siblingTemp = localParent?.takeIf { it.isDirectory && it.canWrite() }
        val temp = File.createTempFile(".material-files-", ".tmp",
            siblingTemp ?: application.cacheDir)
        val streams = java.util.Collections.synchronizedList(mutableListOf<InputStream>())
        try {
            RandomAccessFile(temp, "rw").use { file ->
                val archive = SevenZip.openOutArchive7z()
                try {
                    // The native default can scale its memory use with the device's CPU count.
                    // Keep compression bounded for large files on phones.
                    val isLargeArchive = items.sumOf { it.size } >= 64L * 1024 * 1024
                    val memory = android.app.ActivityManager.MemoryInfo()
                    (application.getSystemService(android.content.Context.ACTIVITY_SERVICE)
                        as android.app.ActivityManager).getMemoryInfo(memory)
                    archive.setThreadCount(if (isLargeArchive && memory.totalMem >=
                        6L * 1024 * 1024 * 1024) 2 else 1)
                    archive.setLevel(if (isLargeArchive) 1 else 3)
                    if (isLargeArchive) archive.setSolid(false)
                    if (password != null && headerEncryption) archive.setHeaderEncryption(true)
                    archive.createArchive(RandomAccessFileOutStream(file), items.size,
                        object : IOutCreateCallback<IOutItem7z>, ICryptoGetTextPassword {
                            override fun cryptoGetTextPassword(): String? = password
                            override fun setTotal(total: Long) {}
                            override fun setCompleted(complete: Long) { onProgress(complete) }
                            override fun setOperationResult(operationResultOk: Boolean) {
                                if (!operationResultOk) throw java.io.IOException("7z compression failed")
                            }
                            override fun getItemInformation(index: Int,
                                factory: OutItemFactory<IOutItem7z>): IOutItem7z {
                                val source = items[index]
                                return factory.createOutItem().apply {
                                    propertyPath = source.name
                                    propertyIsDir = source.directory
                                    dataSize = source.size
                                    propertyLastModificationTime = java.util.Date(source.modified)
                                }
                            }
                            override fun getStream(index: Int): ISequentialInStream? {
                                val source = items[index]
                                if (source.directory) return null
                                val input = source.source.newInputStream()
                                streams += input
                                return object : ISequentialInStream {
                                    override fun read(data: ByteArray): Int = try {
                                        // 7-Zip-JBinding expects zero, not InputStream's -1, at EOF.
                                        input.read(data).coerceAtLeast(0)
                                    } catch (error: java.io.IOException) {
                                        throw net.sf.sevenzipjbinding.SevenZipException(
                                            "Could not read archive input", error)
                                    }
                                    override fun close() { input.close() }
                                }
                            }
                        })
                } finally {
                    streams.forEach { it.close() }
                    archive.close()
                }
            }
            var moved = false
            if (siblingTemp != null) {
                try {
                    java8.nio.file.Paths.get(temp.absolutePath).moveTo(destination)
                    moved = true
                } catch (error: java8.nio.file.FileAlreadyExistsException) {
                    throw error
                } catch (error: java.io.IOException) {
                    if (destination.exists()) throw error
                }
            }
            if (!moved) {
                var created = false
                try {
                    destination.newOutputStream(java8.nio.file.StandardOpenOption.CREATE_NEW).use { output ->
                        created = true
                        temp.inputStream().use { it.copyTo(output) }
                    }
                } catch (error: Throwable) {
                    if (created) runCatching { destination.deleteIfExists() }
                    throw error
                }
            }
        } finally {
            temp.delete()
        }
    }

    private fun relative(root: Path, path: Path): String {
        val name = root.relativize(path).toString().replace('\\', '/')
        return if (name.isEmpty()) "" else "/$name"
    }
}
