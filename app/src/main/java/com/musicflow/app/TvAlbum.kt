package com.musicflow.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

@Composable
internal fun TvAlbum(now: TvNow, first: FocusRequester, available: List<Track>,
    play: (List<Track>, Int) -> Unit, close: () -> Unit) {
    val player = now.controller
    val context = androidx.compose.ui.platform.LocalContext.current
    val hint = player?.currentMediaItem?.mediaMetadata?.albumTitle?.toString()
    var listing by remember(now.id) { mutableStateOf<AlbumListing?>(null) }
    var notice by remember(now.id) { mutableStateOf("Загрузка альбома…") }
    var busy by remember(now.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(now.id) {
        try {
            listing = AlbumCatalog.lookup(now.artist,now.title,hint)
            notice = if (listing == null) "Подтверждённый альбом для этой записи не найден." else ""
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { notice = "Не удалось получить список композиций." }
    }
    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TvControl("К плееру", Modifier.focusRequester(first), Icons.Default.ArrowBack, onClick = close)
            listing?.let {
                TvCover(now.id, now.artist, now.title, it.artwork ?: now.art)
                Text(listOfNotNull(it.title,it.artist,it.year).joinToString(" · "),modifier = Modifier.weight(1f),color = cream,
                    fontWeight = FontWeight.Bold,fontSize = 21.sp,maxLines = 2,overflow = TextOverflow.Ellipsis)
                if (albumPublicPage(it.releaseId) != null) {
                    TvControl("Поделиться альбомом", icon = Icons.Default.Share, iconOnly = true) { shareAlbum(context, it) }
                }
            }
        }
        if (notice.isNotBlank()) Text(notice,color = honey)
        listing?.let { album ->
            LazyColumn {
                itemsIndexed(album.tracks) { i,song ->
                    val artist = song.artist.ifBlank { album.artist }
                    val current = musicKey(song.title) == musicKey(now.title) && musicKey(artist) == musicKey(now.artist)
                    TvSongRow(i,song.title,artist,album.artwork ?: now.art,current,
                        detail = if (song.durationMs > 0) tvTime(song.durationMs) else "") {
                        if (current) close() else if (!busy) {
                            busy = true
                            notice = "Поиск записи…"
                            scope.launch {
                                try {
                                    val seconds = song.durationMs / 1000
                                    val known = available.filter {
                                        it.id.substringBefore(':') in setOf("zaycev","mailru") &&
                                            recordingMatches(it,artist,song.title,seconds)
                                    }
                                    val match = if (known.isNotEmpty())
                                        combineMusicTracks(emptyList(),known).first()
                                    else PlaybackService.tvSongs?.first(ChartPlaylistQueue.Lookup(artist,song.title,seconds))
                                    if (player?.currentMediaItem?.mediaId != now.id) return@launch
                                    if (match == null) notice = "Для композиции нет доступного аудиопотока."
                                    else {
                                        val queue = albumQueue(album,i,match,available)
                                        play(queue.tracks,queue.selectedIndex)
                                        close()
                                    }
                                } catch (e: CancellationException) { throw e }
                                catch (_: Exception) { notice = "Не удалось запустить выбранную композицию." }
                                finally { busy = false }
                            }
                        }
                    }
                }
            }
        }
    }
}
