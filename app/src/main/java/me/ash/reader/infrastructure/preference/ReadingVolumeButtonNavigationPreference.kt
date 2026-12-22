package me.ash.reader.infrastructure.preference

import android.content.Context
import androidx.compose.runtime.compositionLocalOf
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.ash.reader.ui.ext.DataStoreKey
import me.ash.reader.ui.ext.DataStoreKey.Companion.readingVolumeButtonNavigation
import me.ash.reader.ui.ext.dataStore
import me.ash.reader.ui.ext.put

val LocalReadingVolumeButtonNavigation =
    compositionLocalOf<ReadingVolumeButtonNavigationPreference> {
        ReadingVolumeButtonNavigationPreference.default
    }

sealed class ReadingVolumeButtonNavigationPreference(val value: Boolean) : Preference() {
    data object ON : ReadingVolumeButtonNavigationPreference(true)

    data object OFF : ReadingVolumeButtonNavigationPreference(false)

    override fun put(context: Context, scope: CoroutineScope) {
        scope.launch {
            context.dataStore.put(DataStoreKey.readingVolumeButtonNavigation, value)
        }
    }

    fun toggle(context: Context, scope: CoroutineScope) {
        (!this).put(context, scope)
    }

    companion object {

        val default = OFF
        val values = listOf(ON, OFF)
        private val key = booleanPreferencesKey(readingVolumeButtonNavigation)

        fun fromPreferences(preferences: Preferences) =
            when (preferences[key]) {
                true -> ON
                false -> OFF
                else -> default
            }
    }
}

operator fun ReadingVolumeButtonNavigationPreference.not(): ReadingVolumeButtonNavigationPreference =
    when (value) {
        true -> ReadingVolumeButtonNavigationPreference.OFF
        false -> ReadingVolumeButtonNavigationPreference.ON
    }
