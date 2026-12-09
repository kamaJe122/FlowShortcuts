package com.flowshortcuts.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.flowshortcuts.app.model.AppPersistedState
import com.flowshortcuts.app.model.AutomationRule
import com.flowshortcuts.app.model.DefaultSeeds
import com.flowshortcuts.app.model.ExecutionLog
import com.flowshortcuts.app.model.FocusMode
import com.flowshortcuts.app.model.FocusSchedule
import com.flowshortcuts.app.model.Shortcut
import com.flowshortcuts.app.model.SystemModeMapping
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.appDataStore: DataStore<Preferences> by preferencesDataStore(name = "flow_shortcuts_store")

class AppRepository private constructor(private val appContext: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val stateKey = stringPreferencesKey("persisted_state_v1")

    val stateFlow: Flow<AppPersistedState> = appContext.appDataStore.data.map { prefs ->
        val raw = prefs[stateKey]
        val decoded = if (raw.isNullOrBlank()) {
            AppPersistedState()
        } else {
            runCatching { json.decodeFromString<AppPersistedState>(raw) }
                .getOrElse { AppPersistedState() }
        }
        ensureSystemBuiltIns(decoded)
    }

    private fun ensureSystemBuiltIns(state: AppPersistedState): AppPersistedState {
        if (state.focusModes.any { it.id == "pixel_dnd" }) return state
        val mutable = state.focusModes.toMutableList()
        val insertIdx = (mutable.indexOfFirst { it.id == "default" } + 1).coerceIn(0, mutable.size)
        mutable.add(insertIdx, DefaultSeeds.pixelDndFocusMode())
        val nextFallback = if (state.systemDndFallbackFocusModeId == "work") {
            "pixel_dnd"
        } else {
            state.systemDndFallbackFocusModeId
        }
        return state.copy(
            focusModes = mutable,
            systemDndFallbackFocusModeId = nextFallback
        )
    }

    suspend fun getSnapshot(): AppPersistedState = stateFlow.first()

    suspend fun updateState(transform: (AppPersistedState) -> AppPersistedState): AppPersistedState {
        var updated = AppPersistedState()
        appContext.appDataStore.edit { prefs ->
            val currentRaw = prefs[stateKey]?.let { raw ->
                runCatching { json.decodeFromString<AppPersistedState>(raw) }.getOrNull()
            } ?: AppPersistedState()
            val current = ensureSystemBuiltIns(currentRaw)
            updated = transform(current)
            prefs[stateKey] = json.encodeToString(updated)
        }
        return updated
    }

    suspend fun setActiveFocusModeId(focusId: String) {
        updateState { it.copy(activeFocusModeId = focusId) }
    }

    suspend fun upsertFocusMode(mode: FocusMode) {
        updateState { state ->
            val exists = state.focusModes.any { it.id == mode.id }
            val next = if (exists) {
                state.focusModes.map { if (it.id == mode.id) mode else it }
            } else {
                state.focusModes + mode
            }
            state.copy(focusModes = next)
        }
    }

    suspend fun deleteFocusMode(modeId: String) {
        if (modeId == "default" || modeId == "pixel_dnd") return
        updateState { state ->
            val nextActive = if (state.activeFocusModeId == modeId) "default" else state.activeFocusModeId
            state.copy(
                activeFocusModeId = nextActive,
                focusModes = state.focusModes.filterNot { it.id == modeId },
                schedules = state.schedules.filterNot { it.focusModeId == modeId }
            )
        }
    }

    suspend fun upsertSchedule(schedule: FocusSchedule) {
        updateState { state ->
            val exists = state.schedules.any { it.id == schedule.id }
            val next = if (exists) {
                state.schedules.map { if (it.id == schedule.id) schedule else it }
            } else {
                state.schedules + schedule
            }
            state.copy(schedules = next)
        }
    }

    suspend fun deleteSchedule(scheduleId: String) {
        updateState { state ->
            state.copy(schedules = state.schedules.filterNot { it.id == scheduleId })
        }
    }

    suspend fun upsertShortcut(shortcut: Shortcut) {
        updateState { state ->
            val exists = state.shortcuts.any { it.id == shortcut.id }
            val next = if (exists) {
                state.shortcuts.map { if (it.id == shortcut.id) shortcut else it }
            } else {
                listOf(shortcut) + state.shortcuts
            }
            state.copy(shortcuts = next)
        }
    }

    suspend fun deleteShortcut(shortcutId: String) {
        updateState { state ->
            state.copy(shortcuts = state.shortcuts.filterNot { it.id == shortcutId })
        }
    }

    suspend fun upsertAutomation(rule: AutomationRule) {
        updateState { state ->
            val exists = state.automations.any { it.id == rule.id }
            val next = if (exists) {
                state.automations.map { if (it.id == rule.id) rule else it }
            } else {
                listOf(rule) + state.automations
            }
            state.copy(automations = next)
        }
    }

    suspend fun deleteAutomation(ruleId: String) {
        updateState { state ->
            state.copy(automations = state.automations.filterNot { it.id == ruleId })
        }
    }

    suspend fun setSyncWithSystemDnd(enabled: Boolean) {
        updateState { it.copy(syncWithSystemDnd = enabled) }
    }

    suspend fun setSystemDndFallbackFocusModeId(focusModeId: String) {
        updateState { it.copy(systemDndFallbackFocusModeId = focusModeId) }
    }

    suspend fun setEmbedModesInAndroidSystem(enabled: Boolean) {
        updateState { it.copy(embedModesInAndroidSystem = enabled) }
    }

    suspend fun upsertSystemModeMapping(mapping: SystemModeMapping) {
        updateState { state ->
            val exists = state.systemModeMappings.any { it.id == mapping.id }
            val next = if (exists) {
                state.systemModeMappings.map { if (it.id == mapping.id) mapping else it }
            } else {
                listOf(mapping) + state.systemModeMappings
            }
            state.copy(systemModeMappings = next)
        }
    }

    suspend fun deleteSystemModeMapping(mappingId: String) {
        updateState { state ->
            state.copy(systemModeMappings = state.systemModeMappings.filterNot { it.id == mappingId })
        }
    }

    suspend fun recordSystemSignal(signalSummary: String) {
        updateState { state ->
            val dedup = (listOf(signalSummary) + state.recentSystemSignals.filterNot { it == signalSummary }).take(15)
            state.copy(recentSystemSignals = dedup)
        }
    }

    suspend fun setBackgroundMonitorEnabled(enabled: Boolean) {
        updateState { it.copy(backgroundMonitorEnabled = enabled) }
    }

    suspend fun saveLastKnownLocation(lat: Double, lon: Double, label: String) {
        updateState {
            it.copy(
                lastKnownLat = lat,
                lastKnownLon = lon,
                lastKnownLocationLabel = label,
                lastLocationCheckMillis = System.currentTimeMillis()
            )
        }
    }

    suspend fun appendLog(source: String, title: String, detail: String, success: Boolean = true) {
        val entry = ExecutionLog(
            source = source,
            title = title,
            detail = detail,
            success = success
        )
        updateState { state ->
            state.copy(logs = (listOf(entry) + state.logs).take(80))
        }
    }

    suspend fun clearLogs() {
        updateState { it.copy(logs = emptyList()) }
    }

    companion object {
        @Volatile
        private var instance: AppRepository? = null

        fun getInstance(context: Context): AppRepository {
            return instance ?: synchronized(this) {
                instance ?: AppRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
