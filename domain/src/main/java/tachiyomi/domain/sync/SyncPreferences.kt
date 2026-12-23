package tachiyomi.domain.sync

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

@Inject
@SingleIn(AppScope::class)
class SyncPreferences(
    preferenceStore: PreferenceStore,
) {

    val serverUrl: Preference<String> = preferenceStore.getString("sync_server_url", "")

    val apiKey: Preference<String> = preferenceStore.getString(Preference.privateKey("sync_api_key"), "")

    val lastResult: Preference<String> = preferenceStore.getString(Preference.appStateKey("sync_last_result"), "")

    /** Sync when the app is opened or left, and hourly. Does nothing until the server is set up. */
    val autoSync: Preference<Boolean> = preferenceStore.getBoolean("sync_automatically", true)

    /** Protocol v2, where the server merges. Still being tested; v1 is what's used without it. */
    val useV2: Preference<Boolean> = preferenceStore.getBoolean("sync_use_v2", false)

    /** How a v2 server tells this device from the others. */
    val deviceId: Preference<String> = preferenceStore.getString(Preference.appStateKey("sync_device_id"), "")

    val positionV2: Preference<String> = preferenceStore.getString(Preference.appStateKey("sync_position_v2"), "")
}
