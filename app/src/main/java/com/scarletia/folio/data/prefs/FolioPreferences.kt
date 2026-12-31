package com.scarletia.folio.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.scarletia.folio.domain.model.ThemePreference
import com.scarletia.folio.domain.model.TranslationEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("folio_prefs")

data class FolioSettings(
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val concurrentDownloads: Int = 3,
    val translationEngine: TranslationEngine = TranslationEngine.MLKIT,
    val llmBaseUrl: String = "https://api.openai.com/v1",
    val llmApiKey: String = "",
    val llmModel: String = "gpt-4o-mini",
    val dataSaver: Boolean = true,
    val readerFontSp: Int = 18,
)

class FolioPreferences(private val context: Context) {
    private val themeKey = stringPreferencesKey("theme")
    private val concurrentKey = intPreferencesKey("concurrent")
    private val engineKey = stringPreferencesKey("engine")
    private val llmBaseKey = stringPreferencesKey("llm_base")
    private val llmKeyKey = stringPreferencesKey("llm_key")
    private val llmModelKey = stringPreferencesKey("llm_model")
    private val dataSaverKey = booleanPreferencesKey("data_saver")
    private val fontKey = intPreferencesKey("reader_font")

    val settings: Flow<FolioSettings> = context.dataStore.data.map { p ->
        FolioSettings(
            theme = runCatching { ThemePreference.valueOf(p[themeKey] ?: "SYSTEM") }.getOrDefault(ThemePreference.SYSTEM),
            concurrentDownloads = (p[concurrentKey] ?: 3).coerceIn(1, 5),
            translationEngine = runCatching { TranslationEngine.valueOf(p[engineKey] ?: "MLKIT") }.getOrDefault(TranslationEngine.MLKIT),
            llmBaseUrl = p[llmBaseKey] ?: "https://api.openai.com/v1",
            llmApiKey = p[llmKeyKey] ?: "",
            llmModel = p[llmModelKey] ?: "gpt-4o-mini",
            dataSaver = p[dataSaverKey] ?: true,
            readerFontSp = p[fontKey] ?: 18,
        )
    }

    suspend fun setTheme(theme: ThemePreference) = context.dataStore.edit { it[themeKey] = theme.name }
    suspend fun setConcurrent(n: Int) = context.dataStore.edit { it[concurrentKey] = n.coerceIn(1, 5) }
    suspend fun setEngine(engine: TranslationEngine) = context.dataStore.edit { it[engineKey] = engine.name }
    suspend fun setLlm(base: String, key: String, model: String) = context.dataStore.edit {
        it[llmBaseKey] = base
        it[llmKeyKey] = key
        it[llmModelKey] = model
    }
    suspend fun setDataSaver(v: Boolean) = context.dataStore.edit { it[dataSaverKey] = v }
    suspend fun setFont(sp: Int) = context.dataStore.edit { it[fontKey] = sp.coerceIn(14, 28) }
}
