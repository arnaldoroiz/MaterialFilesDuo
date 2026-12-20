package me.zhanghai.android.files.navigation

import android.provider.MediaStore
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.Files
import java.net.URI
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.linux.media.MediaScanner

object HiddenFolders {
    private val preferences get() = application.getSharedPreferences("hidden_folders", 0)
    @Volatile private var cachedPaths: Set<String>? = null
    @Volatile private var cachedPathStrings: Set<String>? = null

    private fun paths(): Set<String> = cachedPaths ?: synchronized(this) {
        cachedPaths ?: preferences.getStringSet("paths", emptySet()).orEmpty().toSet()
            .also { cachedPaths = it }
    }

    private fun pathStrings(): Set<String> = cachedPathStrings ?: synchronized(this) {
            cachedPathStrings ?: paths().mapNotNull {
                runCatching { Paths.get(URI.create(it)).toString() }.getOrNull()
            }.toSet().also { cachedPathStrings = it }
        }

    fun contains(path: Path): Boolean = path.toString() in pathStrings()

    fun containsOrDescendant(path: Path): Boolean {
        val candidate = path.toString()
        return pathStrings().any { candidate == it || candidate.startsWith("$it/") }
    }

    @Synchronized
    @Throws(IOException::class)
    fun add(path: Path) {
        ensureNoMedia(path)
        val paths = paths().toMutableSet()
        paths.add(path.toUri().toString())
        cachedPaths = paths
        cachedPathStrings = null
        preferences.edit().putStringSet("paths", paths).apply()
    }

    @Synchronized
    fun remove(path: Path): Boolean {
        val markerRemoved = removeOwnedNoMedia(path)
        val paths = paths().toMutableSet()
        paths.remove(path.toUri().toString())
        cachedPaths = paths
        cachedPathStrings = null
        preferences.edit().putStringSet("paths", paths).apply()
        return markerRemoved
    }

    /** Apply media exclusion to folders hidden by older app versions. Runs off the UI thread. */
    @Synchronized
    fun ensureMediaExcluded() {
        all().forEach { path ->
            runCatching { ensureNoMedia(path) }.onFailure { it.printStackTrace() }
        }
    }

    @Throws(IOException::class)
    private fun ensureNoMedia(path: Path) {
        if (!path.isLinuxPath) return
        if (!Files.isDirectory(path)) throw IOException("Hidden folder is unavailable: $path")
        val marker = path.resolve(MediaStore.MEDIA_IGNORE_FILENAME)
        if (Files.exists(marker)) {
            if (!Files.isRegularFile(marker)) throw IOException("Invalid media marker: $marker")
        } else {
            Files.createFile(marker)
            val owned = preferences.getStringSet("nomedia_owned_paths", emptySet()).orEmpty()
                .toMutableSet()
            owned.add(path.toUri().toString())
            preferences.edit().putStringSet("nomedia_owned_paths", owned).apply()
        }
        val key = path.toUri().toString()
        val refreshed = preferences.getStringSet("media_index_refreshed_paths", emptySet())
            .orEmpty().toMutableSet()
        val directory = File(path.toString())
        if (key !in refreshed || MediaScanner.hasIndexedMedia(directory)) {
            // MediaProvider stores the path in .nomedia after a completed scan and
            // skips later scans until the marker is made dirty again.
            if (key in preferences.getStringSet("nomedia_owned_paths", emptySet()).orEmpty()) {
                FileOutputStream(File(directory, MediaStore.MEDIA_IGNORE_FILENAME), false).close()
            }
            if (MediaScanner.rescanHiddenDirectory(directory)) {
                refreshed.add(key)
                preferences.edit().putStringSet("media_index_refreshed_paths", refreshed).apply()
            } else {
                throw IOException("Media catalog still contains files from $path")
            }
        }
    }

    private fun removeOwnedNoMedia(path: Path): Boolean {
        val key = path.toUri().toString()
        val refreshed = preferences.getStringSet("media_index_refreshed_paths", emptySet())
            .orEmpty().toMutableSet()
        if (refreshed.remove(key)) {
            preferences.edit().putStringSet("media_index_refreshed_paths", refreshed).apply()
        }
        val owned = preferences.getStringSet("nomedia_owned_paths", emptySet()).orEmpty()
            .toMutableSet()
        if (key !in owned) return true
        val marker = path.resolve(MediaStore.MEDIA_IGNORE_FILENAME)
        val removed = runCatching { Files.deleteIfExists(marker) }.isSuccess
        if (removed) {
            owned.remove(key)
            preferences.edit().putStringSet("nomedia_owned_paths", owned).apply()
            if (path.isLinuxPath) {
                runCatching { MediaScanner.scan(File(path.toString())) }
                    .onFailure { it.printStackTrace() }
            }
        }
        return removed
    }

    fun all(): List<Path> = paths()
        .mapNotNull { runCatching { Paths.get(URI.create(it)) }.getOrNull() }
        .sortedBy { it.toString() }
}
