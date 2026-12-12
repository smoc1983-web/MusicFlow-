package com.musicflow.app

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException

/** Local-only access. No filesystem-wide scan; MediaStore visibility and SAF grants are authoritative. */
internal object LocalMediaLibrary {
    fun permissions(kind: LocalMediaKind): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 && kind == LocalMediaKind.VIDEO ->
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(if (kind == LocalMediaKind.AUDIO)
            Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_MEDIA_VIDEO)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun hasPermission(context: Context, kind: LocalMediaKind): Boolean =
        permissions(kind).any { ContextCompat.checkSelfPermission(context,it) == PackageManager.PERMISSION_GRANTED }

    private fun Cursor.str(name: String): String = getColumnIndex(name).takeIf { it >= 0 }
        ?.let { getString(it) }.orEmpty()
    private fun Cursor.num(name: String): Long = getColumnIndex(name).takeIf { it >= 0 }
        ?.let { getLong(it) } ?: 0L

    private fun indexed(context: Context, kind: LocalMediaKind, downloads: Boolean): List<LocalMediaEntry> {
        val modern = Build.VERSION.SDK_INT >= 29
        if (downloads && !modern) return emptyList()
        val volume = if (modern) MediaStore.VOLUME_EXTERNAL else "external"
        val collection = when {
            downloads -> MediaStore.Downloads.getContentUri(volume)
            kind == LocalMediaKind.AUDIO -> MediaStore.Audio.Media.getContentUri(volume)
            else -> MediaStore.Video.Media.getContentUri(volume)
        }
        val fields = mutableListOf("_id","_display_name","mime_type","_size")
        if (modern) fields += listOf("relative_path","volume_name") else fields += "_data"
        if (!downloads) {
            fields += "duration"
            if (kind == LocalMediaKind.AUDIO) fields += listOf("artist","album","album_id")
        }
        val selection = if (modern) "is_pending=0 AND _size>0" else "_size>0"
        return context.contentResolver.query(collection,fields.toTypedArray(),selection,null,null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val name = c.str("_display_name")
                    if (LocalMediaPolicy.kind(name,c.str("mime_type")) != kind) continue
                    val folder = if (modern) c.str("relative_path").trimEnd('/') else
                        c.str("_data").substringBeforeLast('/',"")
                    val vol = c.str("volume_name").ifBlank { volume }
                    val id = c.num("_id")
                    val actualCollection = when {
                        downloads -> MediaStore.Downloads.getContentUri(vol)
                        kind == LocalMediaKind.AUDIO -> MediaStore.Audio.Media.getContentUri(vol)
                        else -> MediaStore.Video.Media.getContentUri(vol)
                    }
                    val uri = ContentUris.withAppendedId(actualCollection,id)
                    val albumId = c.num("album_id")
                    val cover = if (albumId > 0) ContentUris.withAppendedId(
                        Uri.parse("content://media/$vol/audio/albumart"),albumId).toString() else null
                    add(LocalMediaEntry("$vol:$id",uri.toString(),name,kind,folder,
                        c.str("artist").takeUnless { it == "<unknown>" }.orEmpty(),
                        c.str("album").takeUnless { it == "<unknown>" }.orEmpty(),
                        c.num("duration"),c.num("_size"),LocalMediaPolicy.downloaded(folder),cover,
                        albumKey = if (albumId > 0) "album:$vol:$albumId" else null))
                }
            }
        }.orEmpty()
    }

    fun picked(context: Context, uri: Uri, kind: LocalMediaKind): LocalMediaEntry? {
        if (uri.scheme != "content") return null
        val resolver = context.contentResolver
        val data = resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE),null,null,null)
            ?.use { c -> if (c.moveToFirst()) c.str(OpenableColumns.DISPLAY_NAME) to c.num(OpenableColumns.SIZE) else null }
            ?: return null
        if (LocalMediaPolicy.kind(data.first,resolver.getType(uri)) != kind) return null
        // Android may translate a document URI to the same MediaStore row.
        val media = if (Build.VERSION.SDK_INT >= 29) runCatching { MediaStore.getMediaUri(context,uri) }.getOrNull() else null
        val key = media?.let { m ->
            val segments = m.pathSegments
            if (segments.size >= 2 && segments.last().toLongOrNull() != null)
                segments.first() + ":" + segments.last() else null
        } ?: uri.toString()
        return LocalMediaEntry(key,uri.toString(),data.first,kind,bytes=data.second)
    }

    fun keepGrant(context: Context, uri: Uri): Boolean =
        runCatching { context.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess

    fun load(context: Context, kind: LocalMediaKind): List<LocalMediaEntry> {
        val all = mutableListOf<LocalMediaEntry>()
        for (downloads in listOf(false,true)) {
            try { all += indexed(context,kind,downloads) }
            catch (e: CancellationException) { throw e }
            catch (_: SecurityException) { /* SAF and own Downloads remain available. */ }
            catch (_: IllegalArgumentException) { /* Provider may not expose a collection. */ }
        }
        for (grant in context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }) {
            try { picked(context,grant.uri,kind)?.let { all += it } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Deleted files and revoked grants are omitted. */ }
        }
        return LocalMediaPolicy.merge(all)
    }
}
