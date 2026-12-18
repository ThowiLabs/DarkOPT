package com.thowilabs.darkopt

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream

/** Marca que Dark OPT deja en el EXIF para no recomprimir. */
const val DARKOPT_MARK = "DarkOPT-optimized-v1"

data class PhotoItem(
    val id: Long, val name: String, val sizeKb: Long,
    val uri: Uri, val alreadyOptimized: Boolean
)

data class CompressResult(
    val original: PhotoItem, val compressedUri: Uri,
    val compressedKb: Long, val savedKb: Long
)

fun heavyPhotos(context: Context): List<PhotoItem> {
    val items = mutableListOf<PhotoItem>()
    val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val projection = arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.SIZE
    )
    context.contentResolver.query(
        collection, projection,
        "${MediaStore.MediaColumns.SIZE} > ?",
        arrayOf((1024 * 1024).toString()),
        "${MediaStore.MediaColumns.SIZE} DESC"
    )?.use { cursor ->
        while (cursor.moveToNext()) {
            val id = cursor.getLong(0)
            val name = cursor.getString(1) ?: "foto.jpg"
            val uri = android.content.ContentUris.withAppendedId(collection, id)
            val marked = try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    ExifInterface(input).getAttribute(ExifInterface.TAG_USER_COMMENT)
                        ?.contains(DARKOPT_MARK) == true
                } ?: false
            } catch (_: Exception) { false }
            items += PhotoItem(id, name, cursor.getLong(2) / 1024, uri, marked)
        }
    }
    return items
}

/**
 * Comprime sin pérdida visible: máximo 2560 px en el lado largo y
 * JPEG calidad 88. Guarda copia con el mismo nombre, marcada solo
 * en metadatos EXIF, y devuelve
 * KB ahorrados, o -1 si no convino.
 */
fun compressPhoto(context: Context, photo: PhotoItem): CompressResult? {
    val resolver = context.contentResolver
    val bitmap = resolver.openInputStream(photo.uri)?.use {
        BitmapFactory.decodeStream(it)
    } ?: return null
    val maxSide = 2560
    val scale = minOf(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height))
    val scaled = if (scale < 1f) Bitmap.createScaledBitmap(
        bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true
    ) else bitmap
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
    val bytes = out.toByteArray()
    if (bytes.size / 1024 >= photo.sizeKb) return null

    val newName = photo.name.substringBeforeLast('.') + ".jpg"
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, newName)
        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/DarkOPT")
    }
    val newUri = resolver.insert(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
    resolver.openOutputStream(newUri)?.use { it.write(bytes) }
    // Marca EXIF para que la herramienta la salte en el futuro.
    try {
        resolver.openFileDescriptor(newUri, "rw")?.use { fd ->
            val exif = ExifInterface(fd.fileDescriptor)
            exif.setAttribute(ExifInterface.TAG_USER_COMMENT, DARKOPT_MARK)
            exif.saveAttributes()
        }
    } catch (_: Exception) { }
    return CompressResult(
        original = photo,
        compressedUri = newUri,
        compressedKb = (bytes.size / 1024).toLong(),
        savedKb = photo.sizeKb - bytes.size / 1024
    )
}

/** Ruta física de una foto para borrarla vía Shizuku. */
fun photoPath(context: Context, uri: Uri): String? {
    context.contentResolver.query(
        uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null
    )?.use { cursor ->
        if (cursor.moveToFirst()) return cursor.getString(0)
    }
    return null
}
