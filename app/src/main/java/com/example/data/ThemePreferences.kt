package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.forgeDataStore: DataStore<Preferences> by preferencesDataStore(name = "forge_prefs")

class ThemePreferences(private val context: Context) {
  private val themeKey = stringPreferencesKey("theme_preference")

  val themePreference: Flow<ThemePreference> = context.forgeDataStore.data.map { prefs ->
    val stored = prefs[themeKey]
    ThemePreference.entries.firstOrNull { it.name == stored } ?: ThemePreference.DARK
  }

  suspend fun setThemePreference(preference: ThemePreference) {
    context.forgeDataStore.edit { prefs ->
      prefs[themeKey] = preference.name
    }
  }
}
