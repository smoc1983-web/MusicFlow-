package com.musicflow.app

internal enum class TvPage(val title: String) {
    Home("Главная"), Search("Поиск"), Music("Музыка"), Radio("Радио"), Cinema("Кино"),
    Channels("ТВ"), Torrents("Торренты"), Favorites("Избранное"), Settings("Настройки"),
    History("История"), Chart("ТОП песен"), Genres("Жанры"), Local("Моя музыка"),
    Popular("Популярное"), Fresh("Новинки"), Collections("Подборки"), Themes("Оформление"),
    Queue("Очередь"), Player("Плеер"), Diagnostics("Диагностика"), Performance("Производительность");

    fun backTo(source: TvPage) = when (this) {
        Queue, Player -> source
        History -> if (source == Music) Music else Settings
        Themes, Diagnostics, Performance -> Settings
        Genres, Local, Popular, Collections, Fresh -> Music
        else -> Home
    }
}

internal fun tvSeek(position: Long, duration: Long, direction: Int): Long? =
    if (duration <= 0L) null else (position + direction * 10_000L).coerceIn(0L, duration)

internal fun tvTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return (seconds / 60).toString() + ":" + (seconds % 60).toString().padStart(2, '0')
}

// Some x86 TVs advertise an ARM ABI through translation. Loading the Go
// runtime through that bridge can abort the process before Kotlin can catch it.
internal fun tvNeedsX86Engine(cpu: String, nativeLibraryDir: String): Boolean {
    val intel = cpu in setOf("x86", "x86_64", "i386", "i686", "amd64")
    return intel && nativeLibraryDir.trimEnd('/').substringAfterLast('/') in setOf("arm", "arm64")
}

internal val tvMusicPages = listOf(
    TvPage.Chart, TvPage.Genres, TvPage.Collections,
    TvPage.Popular, TvPage.Fresh, TvPage.Search,
    TvPage.Local, TvPage.Favorites, TvPage.History
)
