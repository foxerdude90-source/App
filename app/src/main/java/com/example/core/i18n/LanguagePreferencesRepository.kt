package com.example.core.i18n

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.comic.ComicCrawlerEngine
import com.example.core.webfetch.UniversalWebFetcherEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private val Context.languagePrefsDataStore by preferencesDataStore(name = "clipper_language_prefs")

data class PersistedLanguageState(
    val selectedTag: String?,
    val hasCompletedOnboarding: Boolean,
)

data class StartupDiagnostics(
    val cpuCores: Int,
    val maxHeapMb: Int,
    val offlineWebSnapshots: Int,
    val offlineComicSeries: Int,
)

object LanguagePreferencesRepository {

    private val KEY_LANGUAGE_TAG = stringPreferencesKey("selected_language_tag")
    private val KEY_LANGUAGE_CONFIRMED = booleanPreferencesKey("has_completed_language_selection")

    suspend fun readLanguageState(context: Context): PersistedLanguageState = withContext(Dispatchers.IO) {
        val prefs = context.applicationContext.languagePrefsDataStore.data.first()
        PersistedLanguageState(
            selectedTag = prefs[KEY_LANGUAGE_TAG],
            hasCompletedOnboarding = prefs[KEY_LANGUAGE_CONFIRMED] ?: false,
        )
    }

    suspend fun saveLanguageSelection(context: Context, language: AppLanguage) = withContext(Dispatchers.IO) {
        context.applicationContext.languagePrefsDataStore.edit { prefs ->
            prefs[KEY_LANGUAGE_TAG] = language.tag
            prefs[KEY_LANGUAGE_CONFIRMED] = true
        }
    }

    /**
     * Runs real hardware + local offline vault verification during startup loading screen.
     */
    suspend fun runStartupDiagnostics(context: Context): StartupDiagnostics = withContext(Dispatchers.IO) {
        val runtime = Runtime.getRuntime()
        val cores = runtime.availableProcessors().coerceAtLeast(1)
        val maxHeapMb = (runtime.maxMemory() / (1024L * 1024L)).toInt().coerceAtLeast(64)

        val webVaultDir = UniversalWebFetcherEngine.getVaultRootDir(context)
        val comicRootDir = ComicCrawlerEngine.getComicsRootDir(context)
        val webCount = webVaultDir.listFiles()?.count { it.isDirectory } ?: 0
        val comicCount = comicRootDir.listFiles()?.count { it.isDirectory } ?: 0

        StartupDiagnostics(
            cpuCores = cores,
            maxHeapMb = maxHeapMb,
            offlineWebSnapshots = webCount,
            offlineComicSeries = comicCount,
        )
    }
}
