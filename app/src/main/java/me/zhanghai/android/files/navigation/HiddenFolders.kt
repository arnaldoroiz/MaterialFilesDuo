package me.zhanghai.android.files.navigation

import java8.nio.file.Path
import java8.nio.file.Paths
import java.net.URI
import me.zhanghai.android.files.app.application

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

    fun add(path: Path) {
        val paths = paths().toMutableSet()
        paths.add(path.toUri().toString())
        cachedPaths = paths
        cachedPathStrings = null
        preferences.edit().putStringSet("paths", paths).apply()
    }

    fun remove(path: Path) {
        val paths = paths().toMutableSet()
        paths.remove(path.toUri().toString())
        cachedPaths = paths
        cachedPathStrings = null
        preferences.edit().putStringSet("paths", paths).apply()
    }

    fun all(): List<Path> = paths()
        .mapNotNull { runCatching { Paths.get(URI.create(it)) }.getOrNull() }
        .sortedBy { it.toString() }
}
