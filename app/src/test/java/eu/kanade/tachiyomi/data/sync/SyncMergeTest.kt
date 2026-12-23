package eu.kanade.tachiyomi.data.sync

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.async.coroutines.awaitAsOne
import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.data.backup.create.creators.MangaBackupCreator
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaRestorer
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Test
import tachiyomi.data.Database
import tachiyomi.data.DatabaseBindings
import tachiyomi.data.backup.ModificationTimeRepositoryImpl
import tachiyomi.data.backup.RestoreRepositoryImpl
import tachiyomi.data.category.CategoryRepositoryImpl
import tachiyomi.data.chapter.ChapterRepositoryImpl
import tachiyomi.data.history.HistoryRepositoryImpl
import tachiyomi.data.manga.MangaRepositoryImpl
import tachiyomi.data.track.TrackRepositoryImpl
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.NewCategory
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.manga.interactor.FetchInterval
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.source.service.SourceManager
import java.util.Properties
import kotlin.time.Clock

/**
 * Two devices with real databases, syncing the way SyncWorker does: restore what the server holds, then push.
 */
class SyncMergeTest {

    private var server: ByteArray? = null

    private class Device {
        val driver = JdbcSqliteDriver(
            JdbcSqliteDriver.IN_MEMORY,
            Properties().apply { put("foreign_keys", "true") },
        ).also { Database.Schema.synchronous().create(it) }
        val database = DatabaseBindings.providesDatabase(driver)
        val manga = MangaRepositoryImpl(database)
        val chapters = ChapterRepositoryImpl(database)
        val categories = CategoryRepositoryImpl(database)
        private val tracks = TrackRepositoryImpl(database)

        private val restorer = MangaRestorer(
            restoreRepository = RestoreRepositoryImpl(database, manga, chapters, tracks, categories),
            getCategories = GetCategories(categories),
            fetchInterval = FetchInterval(GetChaptersByMangaId(chapters)),
            sourceManager = mockk<SourceManager> {
                coEvery { getOrStub(any()) } returns mockk { every { language } returns "en" }
            },
        )
        private val creator = MangaBackupCreator(
            mangaRepository = manga,
            chapterRepository = chapters,
            categoryRepository = categories,
            historyRepository = HistoryRepositoryImpl(database),
            trackRepository = tracks,
            modificationTimeRepository = ModificationTimeRepositoryImpl(database),
        )

        suspend fun restore(backup: Backup, isSync: Boolean) {
            restorer.restore(backup.backupManga, backup.backupCategories, isSync)
        }

        suspend fun backup(): Backup {
            val entries = manga.getFavorites() + manga.getReadMangaNotInLibrary()
            return Backup(
                backupManga = creator(entries, BackupOptions()).toList(),
                backupCategories = categories.getAll()
                    .map { BackupCategory(name = it.name, order = it.order, flags = it.flags) },
            )
        }

        suspend fun addCategory(name: String) = categories.insert(NewCategory(name = name, flags = 0))

        suspend fun entry(): Manga = manga.getMangaByUrlAndSourceId(URL, SOURCE)!!

        suspend fun chapter(): Chapter = chapters.getChapterByMangaId(entry().id).single()

        suspend fun categoryNames(): List<String> =
            categories.getCategoriesByMangaIds(listOf(entry().id)).values.flatten().map { it.name }.sorted()

        suspend fun setRead(read: Boolean, at: Long) {
            val chapter = chapter()
            chapters.update(ChapterUpdate(chapter.id) { this.read = read })
            // The trigger stamps the current time; replace it to control the order of events
            val stamped = database.chapterQueries.getProgressModifiedAtByMangaIds(listOf(chapter.mangaId))
                .awaitAsList()
            check(stamped.single().state_progress_modified_at > 1_000_000) { "Change was not recorded" }
            database.chapterQueries.setProgressModifiedAt(at, chapter.id)
        }

        suspend fun setFavorite(favorite: Boolean, at: Long) {
            val id = entry().id
            manga.update(MangaUpdate(id) { favoriteAt = if (favorite) Clock.System.now() else null })
            stampLibrary(id, at)
        }

        suspend fun setCategories(vararg names: String, at: Long) {
            val id = entry().id
            val ids = categories.getAll().filter { it.name in names }.map { it.id }
            manga.setMangaCategories(id, ids)
            stampLibrary(id, at)
        }

        private suspend fun stampLibrary(id: Long, at: Long) {
            check(database.mangaQueries.getLibraryModifiedAt(id).awaitAsOne() > 1_000_000) { "Change was not recorded" }
            database.mangaQueries.setLibraryModifiedAt(at, id)
        }
    }

    private suspend fun Device.sync() {
        server?.let { restore(ProtoBuf.decodeFromByteArray(Backup.serializer(), it), isSync = true) }
        server = ProtoBuf.encodeToByteArray(Backup.serializer(), backup())
    }

    /** Two devices holding the same library entry, never changed on either. */
    private suspend fun pair(read: Boolean = false): Pair<Device, Device> {
        val seed = Backup(
            backupManga = listOf(
                BackupManga(
                    source = SOURCE,
                    url = URL,
                    title = "Title",
                    dateAdded = 1_700_000_000_000,
                    categories = listOf(1),
                    chapters = listOf(BackupChapter(url = "/chapter/1", name = "Chapter 1", read = read)),
                ),
            ),
            backupCategories = listOf(BackupCategory(name = "Reading", order = 1)),
        )
        val devices = Device() to Device()
        devices.toList().forEach { device ->
            device.addCategory("Reading")
            device.addCategory("Done")
            device.restore(seed, isSync = false)
        }
        return devices
    }

    @Test
    fun `unreading carries over`() = runTest {
        val (a, b) = pair(read = true)
        a.setRead(false, at = 1000)

        a.sync()
        b.sync()
        a.sync()

        a.chapter().read shouldBe false
        b.chapter().read shouldBe false
    }

    @Test
    fun `unreading survives syncing after the other device`() = runTest {
        val (a, b) = pair(read = true)
        a.setRead(false, at = 1000)

        b.sync()
        a.sync()
        b.sync()

        a.chapter().read shouldBe false
        b.chapter().read shouldBe false
    }

    @Test
    fun `the newest reading change wins`() = runTest {
        val (a, b) = pair(read = true)
        a.setRead(false, at = 1000)
        a.setRead(true, at = 1500)
        b.setRead(false, at = 2000)

        a.sync()
        b.sync()
        a.sync()

        a.chapter().read shouldBe false
        b.chapter().read shouldBe false
    }

    @Test
    fun `removing from the library carries over, and adding again later wins`() = runTest {
        val (a, b) = pair()
        a.setFavorite(false, at = 1000)

        a.sync()
        b.sync()
        b.entry().favorite shouldBe false

        b.setFavorite(true, at = 2000)
        b.sync()
        a.sync()

        a.entry().favorite shouldBe true
        b.entry().favorite shouldBe true
    }

    @Test
    fun `moving between categories carries over`() = runTest {
        val (a, b) = pair()
        a.setCategories("Done", at = 1000)

        a.sync()
        b.sync()
        a.sync()

        a.categoryNames() shouldBe listOf("Done")
        b.categoryNames() shouldBe listOf("Done")
    }

    @Test
    fun `a category change survives syncing after the other device`() = runTest {
        val (a, b) = pair()
        a.setCategories("Done", at = 1000)

        b.sync()
        a.sync()
        b.sync()

        a.categoryNames() shouldBe listOf("Done")
        b.categoryNames() shouldBe listOf("Done")
    }

    @Test
    fun `leaving every category carries over`() = runTest {
        val (a, b) = pair()
        a.setCategories(at = 1000)

        b.sync()
        a.sync()
        b.sync()

        a.categoryNames() shouldBe emptyList()
        b.categoryNames() shouldBe emptyList()
    }

    @Test
    fun `a first sync of unstamped devices keeps everything read`() = runTest {
        val (_, b) = pair(read = true)
        val (a, _) = pair(read = false)

        a.sync()
        b.sync()
        a.sync()

        a.chapter().read shouldBe true
        b.chapter().read shouldBe true
    }

    @Test
    fun `restoring a backup by hand only adds progress`() = runTest {
        val (a, _) = pair(read = false)
        val old = a.backup()
        a.setRead(true, at = 1000)

        a.restore(old, isSync = false)

        a.chapter().read shouldBe true
    }

    @Test
    fun `updating an existing library adds change tracking`() = runTest {
        val (a, _) = pair(read = true)
        // Take the database back to how it was before the tracking
        listOf(
            "manga_library_modified",
            "manga_category_added",
            "manga_category_removed",
            "chapter_progress_modified",
        ).forEach { a.driver.execute(null, "DROP TRIGGER $it", 0) }
        a.driver.execute(null, "ALTER TABLE manga DROP COLUMN state_library_modified_at", 0)
        a.driver.execute(null, "ALTER TABLE chapter DROP COLUMN state_progress_modified_at", 0)

        Database.Schema.synchronous().migrate(a.driver, Database.Schema.version - 1, Database.Schema.version)

        // Each of these fails unless the change gets recorded
        a.setRead(false, at = 1000)
        a.setFavorite(false, at = 1000)
        a.setCategories(at = 1000)
        a.chapter().read shouldBe false
    }

    private companion object {
        const val SOURCE = 1L
        const val URL = "/title/1"
    }
}
