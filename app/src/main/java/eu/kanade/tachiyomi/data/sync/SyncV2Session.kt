package eu.kanade.tachiyomi.data.sync

import eu.kanade.tachiyomi.data.backup.BackupReader
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import kotlinx.serialization.protobuf.ProtoBuf
import okio.Buffer
import tachiyomi.domain.backup.model.SyncCategory
import tachiyomi.domain.backup.model.SyncStamp
import tachiyomi.domain.backup.repository.SyncStateRepository

/** Where this device has got to in the server's history. */
data class SyncPosition(val cursor: Long = 0, val fullRequested: Boolean = false)

/**
 * One v2 sync: send this device's library, then apply what the server says it is missing.
 */
class SyncV2Session(
    private val client: SyncV2Client,
    private val syncStateRepository: SyncStateRepository,
    private val parser: ProtoBuf,
    private val createUpload: suspend () -> ByteArray,
    /** Restores the entries of an uncompressed backup, throwing if it couldn't restore them all. */
    private val restore: suspend (ByteArray) -> Unit,
) {

    /**
     * @return the position to continue from. Only keep it if this returns, so that a failed sync is repeated.
     */
    suspend fun sync(position: SyncPosition): SyncPosition {
        client.checkSupported()

        val deletedCategories = syncStateRepository.getPendingCategoryDeletions()
        // Read before building the upload, so that each of these is certainly in it
        val uploadedCategories = syncStateRepository.getCategories().mapTo(mutableSetOf()) { it.uid }
        val answer = client.merge(
            upload = createUpload(),
            cursor = position.cursor,
            full = position.cursor == 0L || position.fullRequested,
            deletedCategories = deletedCategories,
        )
        syncStateRepository.markCategoryDeletionsSent(deletedCategories)

        if (answer.changed) {
            val categories = BackupReader(Buffer().write(answer.body), parser).readMetadata().backupCategories
            syncStateRepository.applyCategories(categories.map { it.toSyncCategory() }, uploadedCategories)
            if (answer.body.isNotEmpty()) restore(answer.body)
        }
        return SyncPosition(answer.cursor, answer.fullRequested)
    }

    private fun BackupCategory.toSyncCategory() =
        SyncCategory(
            id = 0,
            name = name,
            order = order,
            flags = flags,
            uid = uid,
            stamp = SyncStamp(version, lastModifiedAt),
        )
}
