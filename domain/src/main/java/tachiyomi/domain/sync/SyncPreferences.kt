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
}
