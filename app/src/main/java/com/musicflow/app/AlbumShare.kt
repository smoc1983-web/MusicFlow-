package com.musicflow.app

import android.content.Context
import android.content.Intent
import android.widget.Toast

internal fun shareAlbum(context: Context, album: AlbumListing) {
    val page = albumPublicPage(album.releaseId) ?: return
    val caption = listOf(album.artist, album.title).filter {
        it.isNotBlank() && it.length <= 200 && it.none { c -> c.isISOControl() || c == '/' || c == '\\' }
    }.joinToString(" — ")
    val message = if (caption.isBlank()) page else caption + "\n" + page
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message)
    try {
        context.startActivity(Intent.createChooser(send, "Поделиться альбомом"))
    } catch (_: android.content.ActivityNotFoundException) {
        Toast.makeText(context, "Нет приложений для отправки", Toast.LENGTH_SHORT).show()
    }
}
