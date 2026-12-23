package tachiyomi.domain.backup.repository

import tachiyomi.domain.backup.model.RestoredManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate

interface RestoreRepository {

    /**
     * Restores [entries] all together: either every one of them is restored or none is. [update] is what to change on each
     * entry once its chapters and history are in place, and is part of the same all-or-nothing restore.
     *
     * A restore only ever adds progress. With [newestWins], used by sync, whichever side changed library state or
     * reading progress last replaces the other, so that removing and unreading carry over.
     */
    suspend fun restoreManga(
        entries: List<RestoredManga>,
        newestWins: Boolean = false,
        update: suspend (Manga) -> MangaUpdate,
    )
}
