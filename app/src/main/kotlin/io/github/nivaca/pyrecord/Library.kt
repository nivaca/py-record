// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Las grabaciones, en la carpeta Música/py-record del teléfono, mediante el
 * MediaStore de Android: así las ven el explorador de archivos, otras apps y
 * el ordenador por USB, sin pedir permiso para escribir.
 *
 * Mientras se graba, el archivo está «pendiente» (oculto para los demás).
 * Al terminar se publica. Si la app o el teléfono se caen a media
 * grabación, el archivo sigue pendiente: recover() lo arregla (Wav.repair,
 * Flac.repair) y lo publica la próxima vez que se abre la app.
 *
 * Las grabaciones de antes de reinstalar la app ya no son suyas para
 * Android: verlas pide el permiso de leer audio, y cambiarles el nombre o
 * borrarlas, que la persona lo confirme (eso lo hace la ventana).
 */
package io.github.nivaca.pyrecord

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.FileInputStream
import java.io.FileOutputStream

/** A file being written: its address in the MediaStore, its name, and the Sink on it. */
class Output(val uri: Uri, val name: String, private val fd: ParcelFileDescriptor) {
    private val writing = FileOutputStream(fd.fileDescriptor)
    private val reading = FileInputStream(fd.fileDescriptor)
    val sink = ChannelSink(writing.channel, reading.channel)

    fun close() {
        try { writing.close() } catch (_: Exception) {}
        try { reading.close() } catch (_: Exception) {}
        try { fd.close() } catch (_: Exception) {}
    }
}

/** A recording in the list. */
data class Item(
    val uri: Uri,
    val name: String,
    val size: Long,
    val added: Long,          // seconds since 1970
    val mime: String,
    val seconds: Long = -1,   // -1: not known
    val format: String = "",  // "96 kHz · 24-bit · stereo"
)

object Library {
    /** The folder, as the MediaStore writes it. */
    val FOLDER = Environment.DIRECTORY_MUSIC + "/py-record/"

    private fun collection(): Uri = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /** A new, pending file NAME (MIME) in the folder, open for writing. */
    fun create(context: Context, name: String, mime: String): Output {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(collection(), values)
            ?: throw IllegalStateException(context.getString(R.string.cannot_create))
        val fd = try {
            resolver.openFileDescriptor(uri, "rw")
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        } ?: throw IllegalStateException(context.getString(R.string.cannot_create))
        // El nombre de verdad (si ya había uno igual, Android le añade un número)
        return Output(uri, displayName(context, uri) ?: name, fd)
    }

    private fun displayName(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }

    /** Shows the finished file to everyone. */
    fun publish(context: Context, uri: Uri) {
        context.contentResolver.update(uri, ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }, null, null)
    }

    /** Deletes a file of this app's own (an empty recording). */
    fun discard(context: Context, uri: Uri) {
        try { context.contentResolver.delete(uri, null, null) } catch (_: Exception) {}
    }

    /** Recordings left pending by a crash: mended and shown. Returns their names. EXCEPT is the one being
     * recorded now, if any. */
    fun recover(context: Context, except: Uri?): List<String> {
        val resolver = context.contentResolver
        val args = Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION,
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.IS_PENDING} = 1")
            putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(FOLDER))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            }
        }
        @Suppress("DEPRECATION")
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) collection()
        else MediaStore.setIncludePending(collection())
        val found = mutableListOf<Pair<Uri, String>>()
        try {
            resolver.query(uri, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME), args, null)
                ?.use { c ->
                    while (c.moveToNext()) found += ContentUris.withAppendedId(collection(), c.getLong(0)) to c.getString(1)
                }
        } catch (_: Exception) {
            return emptyList()
        }
        val names = mutableListOf<String>()
        for ((u, name) in found) {
            if (u == except) continue
            try {
                val fd = resolver.openFileDescriptor(u, "rw") ?: continue
                val o = Output(u, name, fd)
                val mended = try {
                    if (name.endsWith(".flac", true)) Flac.repair(o.sink) else Wav.repair(o.sink)
                } finally {
                    o.close()
                }
                if (mended) {
                    publish(context, u)
                    names += name
                }
            } catch (_: Exception) {
                // (uno que no se puede abrir se deja como está)
            }
        }
        return names
    }

    /** The recordings in the folder, newest first, with their length and format read from their headers. */
    fun list(context: Context, comma: Boolean): List<Item> = rows(context).map { describe(context, it, comma) }

    /** The newest recording, described, or null if there is none. */
    fun latest(context: Context, comma: Boolean): Item? = rows(context).firstOrNull()?.let { describe(context, it, comma) }

    // Las filas del MediaStore, la más nueva primero (sin abrir los archivos)
    private fun rows(context: Context): List<Item> {
        val resolver = context.contentResolver
        val items = mutableListOf<Item>()
        val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.MIME_TYPE)
        resolver.query(collection(), projection, "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf(FOLDER),
            "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext()) {
                items += Item(ContentUris.withAppendedId(collection(), c.getLong(0)), c.getString(1) ?: "?",
                    c.getLong(2), c.getLong(3), c.getString(4) ?: "")
            }
        }
        return items
    }

    /** ITEM with its length and format, from its header. */
    private fun describe(context: Context, item: Item, comma: Boolean): Item {
        try {
            context.contentResolver.openFileDescriptor(item.uri, "r")?.use { fd ->
                FileInputStream(fd.fileDescriptor).use { input ->
                    val ch = input.channel
                    val sink = ChannelSink(ch, ch)
                    Flac.info(sink)?.let { f ->
                        return item.copy(seconds = if (f.rate > 0) f.total / f.rate else -1,
                            format = Text.format(context, f.rate, f.bits.toString(), f.channels, comma))
                    }
                    Wav.read(sink)?.let { w ->
                        val frames = (sink.size - w.layout.dataStart) / w.frame
                        return item.copy(seconds = if (w.rate > 0) frames / w.rate else -1,
                            format = Text.format(context, w.rate, if (w.float) "32f" else w.bits.toString(),
                                w.channels, comma))
                    }
                }
            }
        } catch (_: Exception) {
        }
        return item
    }

    /** Renames ITEM to NAME (with its extension); throws SecurityException if Android wants it confirmed. */
    fun rename(context: Context, item: Item, name: String) {
        context.contentResolver.update(item.uri, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        }, null, null)
    }

    /** Deletes ITEM; throws SecurityException if Android wants it confirmed. */
    fun delete(context: Context, item: Item) {
        context.contentResolver.delete(item.uri, null, null)
    }
}
