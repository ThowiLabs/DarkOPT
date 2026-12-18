package com.thowilabs.darkopt

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Herramientas tipo SD Maid ejecutadas vía Shizuku (identidad shell). */
object Cleaner {

    data class Item(val label: String, val path: String, val sizeKb: Long)

    private suspend fun sh(command: String): String =
        withContext(Dispatchers.IO) { ShizukuManager.exec(command) ?: "" }

    private fun parseDu(text: String): List<Item> = text.lines().mapNotNull { line ->
        val parts = line.trim().split(Regex("\\s+"), limit = 2)
        if (parts.size < 2) null
        else parts[0].toLongOrNull()?.let { kb ->
            Item(parts[1].substringAfterLast('/'), parts[1], kb)
        }
    }.sortedByDescending { it.sizeKb }

    /** CorpseFinder: carpetas en Android/data y obb de apps ya no instaladas. */
    suspend fun corpseFinder(context: Context): List<Item> {
        val installed = context.packageManager.getInstalledPackages(0)
            .map { it.packageName }.toSet()
        val listing = sh(
            "ls /storage/emulated/0/Android/data 2>/dev/null; " +
            "ls /storage/emulated/0/Android/obb 2>/dev/null"
        )
        val orphans = listing.lines().map { it.trim() }
            .filter { it.contains('.') && it !in installed }
            .distinct()
        if (orphans.isEmpty()) return emptyList()
        val paths = orphans.joinToString(" ") {
            "/storage/emulated/0/Android/data/$it /storage/emulated/0/Android/obb/$it"
        }
        return parseDu(sh("du -sk $paths 2>/dev/null"))
    }

    /** SystemCleaner: carpetas vacías, logs, temporales y miniaturas. */
    suspend fun systemCleaner(): List<Item> {
        val cmd = "find /storage/emulated/0 -maxdepth 4 " +
            "\\( -name '*.log' -o -name '*.tmp' -o -name '.thumbnails' " +
            "-o -name 'Thumbs.db' -o -name '.DS_Store' \\) 2>/dev/null | head -200"
        val paths = sh(cmd).lines().filter { it.startsWith("/") }
        if (paths.isEmpty()) return emptyList()
        return parseDu(sh("du -sk ${paths.joinToString(" ") { "'$it'" }} 2>/dev/null"))
    }

    /** Analyzer: carpetas principales por tamaño. */
    suspend fun analyzer(): List<Item> =
        parseDu(sh("du -sk /storage/emulated/0/* 2>/dev/null | sort -rn | head -20"))

    /** Deduplicator: archivos idénticos por MD5 en Download y DCIM. */
    suspend fun deduplicator(): List<Item> {
        // Agrupar por tamaño primero: solo se calcula MD5 de archivos
        // con el mismo tamaño exacto, y se excluyen archivos enormes.
        val cmd = "find /storage/emulated/0/Download /storage/emulated/0/DCIM " +
            "-type f -size +100k -size -200M -printf '%s %p\\n' 2>/dev/null | " +
            "sort -n | awk '{size=\$1; \$1=\"\"; sub(/^ /,\"\"); " +
            "if (size==prev) {print prevPath; print \$0} prev=size; prevPath=\$0}' | " +
            "sort -u | head -400 | xargs -r -d '\\n' md5sum 2>/dev/null"
        val byHash = mutableMapOf<String, MutableList<String>>()
        sh(cmd).lines().forEach { line ->
            val parts = line.trim().split(Regex("\\s+"), limit = 2)
            if (parts.size == 2) byHash.getOrPut(parts[0]) { mutableListOf() }.add(parts[1])
        }
        val dupPaths = byHash.values.filter { it.size > 1 }
            .flatMap { it.drop(1) } // conservar el primero de cada grupo
        if (dupPaths.isEmpty()) return emptyList()
        return parseDu(sh("du -sk ${dupPaths.joinToString(" ") { "'$it'" }} 2>/dev/null"))
    }

    suspend fun delete(items: List<Item>): String {
        if (items.isEmpty()) return "Nada que borrar"
        val paths = items.joinToString(" ") { "'${it.path}'" }
        val result = sh("rm -rf $paths; echo OK")
        return if (result.contains("OK")) "Borrados ${items.size} elementos"
        else "Error al borrar: $result"
    }

    fun formatKb(kb: Long): String = when {
        kb >= 1024 * 1024 -> "%.2f GB".format(kb / 1048576.0)
        kb >= 1024 -> "%.1f MB".format(kb / 1024.0)
        else -> "$kb KB"
    }
}

/** Extensiones: AppCleaner por app, Swiper y Media Squeeze. */
suspend fun Cleaner.appCaches(): List<Cleaner.Item> {
    val cmd = "du -sk /storage/emulated/0/Android/data/*/cache 2>/dev/null | sort -rn | head -30"
    val text = withContext(Dispatchers.IO) { ShizukuManager.exec(cmd) ?: "" }
    return text.lines().mapNotNull { line ->
        val parts = line.trim().split(Regex("\\s+"), limit = 2)
        if (parts.size < 2) null else parts[0].toLongOrNull()?.let { kb ->
            val pkg = parts[1].removePrefix("/storage/emulated/0/Android/data/")
                .removeSuffix("/cache")
            Cleaner.Item(pkg, parts[1], kb)
        }
    }.filter { it.sizeKb > 0 }
}

suspend fun Cleaner.largeFiles(): List<Cleaner.Item> {
    val cmd = "find /storage/emulated/0/Download /storage/emulated/0/DCIM " +
        "/storage/emulated/0/Movies -type f -size +5M 2>/dev/null"
    val paths = withContext(Dispatchers.IO) { ShizukuManager.exec(cmd) ?: "" }
        .lines().filter { it.startsWith("/") }
    if (paths.isEmpty()) return emptyList()
    val du = withContext(Dispatchers.IO) {
        ShizukuManager.exec("du -sk ${paths.joinToString(" ") { "'$it'" }} 2>/dev/null") ?: ""
    }
    return du.lines().mapNotNull { line ->
        val parts = line.trim().split(Regex("\\s+"), limit = 2)
        if (parts.size < 2) null else parts[0].toLongOrNull()?.let { kb ->
            Cleaner.Item(parts[1].substringAfterLast('/'), parts[1], kb)
        }
    }.sortedByDescending { it.sizeKb }
}

suspend fun Cleaner.images(): List<Cleaner.Item> {
    val cmd = "find /storage/emulated/0/DCIM -type f " +
        "\\( -iname '*.jpg' -o -iname '*.jpeg' -o -iname '*.png' \\) " +
        "-size +1M 2>/dev/null"
    val paths = withContext(Dispatchers.IO) { ShizukuManager.exec(cmd) ?: "" }
        .lines().filter { it.startsWith("/") }
    if (paths.isEmpty()) return emptyList()
    val du = withContext(Dispatchers.IO) {
        ShizukuManager.exec("du -sk ${paths.joinToString(" ") { "'$it'" }} 2>/dev/null") ?: ""
    }
    return du.lines().mapNotNull { line ->
        val parts = line.trim().split(Regex("\\s+"), limit = 2)
        if (parts.size < 2) null else parts[0].toLongOrNull()?.let { kb ->
            Cleaner.Item(parts[1].substringAfterLast('/'), parts[1], kb)
        }
    }.sortedByDescending { it.sizeKb }
}

/** Archivos grandes vía MediaStore: miniatura y apertura nativa. */
data class MediaItem(
    val id: Long, val name: String, val sizeKb: Long,
    val isVideo: Boolean, val uri: android.net.Uri
)

fun largeMedia(context: Context): List<MediaItem> {
    val items = mutableListOf<MediaItem>()
    val collections = listOf(
        android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI to false,
        android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI to true
    )
    for ((collection, isVideo) in collections) {
        val projection = arrayOf(
            android.provider.MediaStore.MediaColumns._ID,
            android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
            android.provider.MediaStore.MediaColumns.SIZE
        )
        context.contentResolver.query(
            collection, projection,
            "${android.provider.MediaStore.MediaColumns.SIZE} > ?",
            arrayOf((5 * 1024 * 1024).toString()),
            "${android.provider.MediaStore.MediaColumns.SIZE} DESC"
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                items += MediaItem(
                    id = id,
                    name = cursor.getString(1) ?: "archivo",
                    sizeKb = cursor.getLong(2) / 1024,
                    isVideo = isVideo,
                    uri = android.content.ContentUris.withAppendedId(collection, id)
                )
            }
        }
    }
    return items.sortedByDescending { it.sizeKb }
}

/** Filtros avanzados: análisis extendido de basura. */
suspend fun Cleaner.extendedJunk(): List<Cleaner.Item> {
    val cmd = "find /storage/emulated/0 -maxdepth 6 " +
        "\\( -name '*.apk' -o -name '*.bak' -o -name '*.old' -o -name '*~' " +
        "-o -name '.trash*' -o -name '*.crdownload' -o -name '*.part' " +
        "-o -name 'debug*.log' -o -name '*.stacktrace' \\) " +
        "-type f 2>/dev/null | head -300"
    val paths = withContext(Dispatchers.IO) { ShizukuManager.exec(cmd) ?: "" }
        .lines().filter { it.startsWith("/") }
    if (paths.isEmpty()) return emptyList()
    val du = withContext(Dispatchers.IO) {
        ShizukuManager.exec("du -sk ${paths.joinToString(" ") { "'$it'" }} 2>/dev/null") ?: ""
    }
    return du.lines().mapNotNull { line ->
        val parts = line.trim().split(Regex("\\s+"), limit = 2)
        if (parts.size < 2) null else parts[0].toLongOrNull()?.let { kb ->
            Cleaner.Item(parts[1].substringAfterLast('/'), parts[1], kb)
        }
    }.sortedByDescending { it.sizeKb }
}

suspend fun Cleaner.emptyFolders(): List<Cleaner.Item> {
    val cmd = "find /storage/emulated/0/Download /storage/emulated/0/DCIM " +
        "/storage/emulated/0/Documents -maxdepth 4 -type d -empty 2>/dev/null | head -100"
    val paths = withContext(Dispatchers.IO) { ShizukuManager.exec(cmd) ?: "" }
        .lines().filter { it.startsWith("/") }
    return paths.map { Cleaner.Item(it.substringAfterLast('/'), it, 0) }
}
