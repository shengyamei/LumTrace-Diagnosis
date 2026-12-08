package org.csu.lumtrace.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "lumtrace_settings")

/**
 * 离线演示开关：打开后症状页、用药禁忌页都只走内置数据，不再发起网络请求。
 */
object OfflineMode {

    private val forcedKey = booleanPreferencesKey("force_offline")

    suspend fun isForced(context: Context): Boolean =
        context.settingsDataStore.data.map { it[forcedKey] ?: false }.first()

    suspend fun setForced(context: Context, value: Boolean) {
        context.settingsDataStore.edit { it[forcedKey] = value }
    }
}
