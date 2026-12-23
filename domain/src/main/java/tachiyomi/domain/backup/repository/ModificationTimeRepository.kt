package tachiyomi.domain.backup.repository

/**
 * When the user last changed things, in seconds. Entries that never changed are left out.
 */
interface ModificationTimeRepository {

    /** Library membership and categories, by manga ID. */
    suspend fun getLibraryModifiedAt(mangaIds: List<Long>): Map<Long, Long>

    /** Reading progress, by manga ID and then chapter URL. */
    suspend fun getProgressModifiedAt(mangaIds: List<Long>): Map<Long, Map<String, Long>>
}
