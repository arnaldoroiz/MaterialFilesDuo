package me.zhanghai.android.files.provider.archive.archiver

import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java8.nio.file.Path
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.archive.ArchivePasswordRequiredException
import me.zhanghai.android.files.provider.common.PosixFileMode
import me.zhanghai.android.files.provider.common.PosixFileType
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.linux.isLinuxPath
import net.sf.sevenzipjbinding.ExtractAskMode
import net.sf.sevenzipjbinding.ExtractOperationResult
import net.sf.sevenzipjbinding.IArchiveExtractCallback
import net.sf.sevenzipjbinding.IArchiveOpenCallback
import net.sf.sevenzipjbinding.ICryptoGetTextPassword
import net.sf.sevenzipjbinding.ISequentialOutStream
import net.sf.sevenzipjbinding.PropID
import net.sf.sevenzipjbinding.SevenZip
import net.sf.sevenzipjbinding.impl.RandomAccessFileInStream

/** Read encrypted 7z archives through the same virtual file system as other archives. */
internal object SevenZipArchiveReader {
    private class LocalArchive(val file: File, private val isTemporary: Boolean) {
        fun release() {
            if (isTemporary) file.delete()
        }
    }

    private class PasswordCallback(private val password: String?) : IArchiveOpenCallback,
        ICryptoGetTextPassword {
        override fun setTotal(files: Long?, bytes: Long?) {}
        override fun setCompleted(files: Long?, bytes: Long?) {}
        override fun cryptoGetTextPassword(): String = password.orEmpty()
    }

    private fun localArchive(file: Path): LocalArchive {
        if (file.isLinuxPath) {
            val local = file.toFile()
            if (local.isFile && local.canRead()) return LocalArchive(local, false)
        }
        val temp = File.createTempFile("read-archive-", ".7z", application.cacheDir)
        try {
            file.newInputStream().use { input -> temp.outputStream().use { input.copyTo(it) } }
            return LocalArchive(temp, true)
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
    }

    fun readEntries(file: Path, passwords: List<String>): List<ReadArchive.Entry> {
        val local = localArchive(file)
        try {
            RandomAccessFile(local.file, "r").use { random ->
                val archive = try {
                    SevenZip.openInArchive(null, RandomAccessFileInStream(random),
                        PasswordCallback(passwords.lastOrNull()))
                } catch (error: Exception) {
                    throw ArchivePasswordRequiredException(file, error.message)
                }
                try {
                    return (0 until archive.numberOfItems).map { index ->
                        val directory = archive.getProperty(index, PropID.IS_FOLDER) == true
                        val name = archive.getStringProperty(index, PropID.PATH)
                            ?.replace('\\', '/')?.trimEnd('/') ?: ""
                        val modified = archive.getProperty(index, PropID.LAST_MODIFICATION_TIME)
                            as? java.util.Date
                        ReadArchive.Entry(name,
                            archive.getProperty(index, PropID.ENCRYPTED) == true,
                            modified?.let { FileTime.fromMillis(it.time) }, null, null,
                            if (directory) PosixFileType.DIRECTORY else PosixFileType.REGULAR_FILE,
                            (archive.getProperty(index, PropID.SIZE) as? Number)?.toLong() ?: 0L,
                            null, null,
                            if (directory) PosixFileMode.DIRECTORY_DEFAULT else PosixFileMode.FILE_DEFAULT,
                            null)
                    }
                } finally { archive.close() }
            }
        } finally { local.release() }
    }

    fun newInputStream(file: Path, passwords: List<String>, entry: ReadArchive.Entry): java.io.InputStream? {
        if (entry.isEncrypted && passwords.isEmpty()) {
            throw ArchivePasswordRequiredException(file, "Password required")
        }
        val local = localArchive(file)
        val outputTemp = File.createTempFile("archive-item-", ".tmp", application.cacheDir)
        try {
            RandomAccessFile(local.file, "r").use { random ->
                val archive = try {
                    SevenZip.openInArchive(null, RandomAccessFileInStream(random),
                        PasswordCallback(passwords.lastOrNull()))
                } catch (error: Exception) {
                    throw ArchivePasswordRequiredException(file, error.message)
                }
                try {
                    val index = (0 until archive.numberOfItems).firstOrNull {
                        archive.getStringProperty(it, PropID.PATH)?.replace('\\', '/')
                            ?.trimEnd('/') == entry.name
                    } ?: run { outputTemp.delete(); return null }
                    outputTemp.outputStream().use { output ->
                        archive.extract(intArrayOf(index), false,
                            object : IArchiveExtractCallback, ICryptoGetTextPassword {
                                override fun cryptoGetTextPassword(): String = passwords.lastOrNull().orEmpty()
                                override fun setTotal(total: Long) {}
                                override fun setCompleted(completed: Long) {}
                                override fun prepareOperation(mode: ExtractAskMode?) {}
                                override fun getStream(item: Int, mode: ExtractAskMode?): ISequentialOutStream =
                                    ISequentialOutStream { data ->
                                        if (mode == ExtractAskMode.EXTRACT) output.write(data)
                                        data.size
                                    }
                                override fun setOperationResult(result: ExtractOperationResult?) {
                                    if (result != ExtractOperationResult.OK) {
                                        throw ArchivePasswordRequiredException(file,
                                            result?.name ?: "7z extraction failed")
                                    }
                                }
                            })
                    }
                } finally { archive.close() }
            }
            return object : FilterInputStream(outputTemp.inputStream()) {
                override fun close() {
                    super.close()
                    outputTemp.delete()
                }
            }
        } catch (error: Throwable) {
            outputTemp.delete()
            if (entry.isEncrypted && error !is ArchivePasswordRequiredException &&
                error is net.sf.sevenzipjbinding.SevenZipException) {
                throw ArchivePasswordRequiredException(file, error.message)
            }
            throw error
        } finally { local.release() }
    }
}
