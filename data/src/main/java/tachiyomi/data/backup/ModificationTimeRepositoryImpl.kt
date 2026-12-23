package tachiyomi.data.backup

import app.cash.sqldelight.async.coroutines.awaitAsList
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.data.Database
import tachiyomi.domain.backup.repository.ModificationTimeRepository

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class ModificationTimeRepositoryImpl(
    private val database: Database,
) : ModificationTimeRepository {

    override suspend fun getLibraryModifiedAt(mangaIds: List<Long>): Map<Long, Long> {
        return database.mangaQueries.getLibraryModifiedAtByIds(mangaIds)
            .awaitAsList()
            .associate { it.id to it.state_library_modified_at }
    }

    override suspend fun getProgressModifiedAt(mangaIds: List<Long>): Map<Long, Map<String, Long>> {
        return database.chapterQueries.getProgressModifiedAtByMangaIds(mangaIds)
            .awaitAsList()
            .groupBy { it.manga_id }
            .mapValues { (_, rows) -> rows.associate { it.remote_url to it.state_progress_modified_at } }
    }
}
