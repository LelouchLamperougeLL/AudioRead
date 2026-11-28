package com.audioread.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "audioread_prefs")

enum class ReaderTheme(val id: String, val label: String, val backgroundHex: String, val foregroundHex: String) {
    LIGHT("light", "Light", "#FAF8F5", "#1C1B1A"),
    SEPIA("sepia", "Sepia", "#F4ECD8", "#3B2F23"),
    DARK("dark", "Dark", "#1C1D20", "#E4E1DA"),
    AMOLED("amoled", "AMOLED", "#000000", "#D6D3CB");

    companion object {
        fun fromId(id: String?): ReaderTheme = entries.firstOrNull { it.id == id } ?: SEPIA
    }
}

enum class ReaderFontFamily(val id: String, val label: String, val cssValue: String) {
    PUBLISHER("publisher", "Publisher", "inherit"),
    SERIF("serif", "Serif", "Georgia, 'Noto Serif', serif"),
    SANS("sans", "Sans-Serif", "system-ui, -apple-system, 'Roboto', sans-serif");

    companion object {
        fun fromId(id: String?): ReaderFontFamily = entries.firstOrNull { it.id == id } ?: PUBLISHER
    }
}

enum class ReaderFlowMode(val id: String, val label: String) {
    PAGINATED("paginated", "Paginated"),
    SCROLLED("scrolled", "Continuous Scroll");

    companion object {
        fun fromId(id: String?): ReaderFlowMode = entries.firstOrNull { it.id == id } ?: PAGINATED
    }
}

data class UserPreferences(
    val rootFolderId: String? = null,
    val rootFolderName: String? = null,
    val readerTheme: ReaderTheme = ReaderTheme.SEPIA,
    val fontSizeSp: Int = 18,
    val lineHeight: Float = 1.55f,
    val marginPx: Int = 28,
    val fontFamily: ReaderFontFamily = ReaderFontFamily.PUBLISHER,
    val flowMode: ReaderFlowMode = ReaderFlowMode.PAGINATED,
    val defaultPlaybackSpeed: Float = 1.0f,
    val skipBackSeconds: Int = 15,
    val skipForwardSeconds: Int = 30,
    val keepScreenOn: Boolean = false,
    val githubUpdateToken: String = "",
    val skippedUpdateVersion: String = ""
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val ROOT_FOLDER_ID = stringPreferencesKey("root_folder_id")
        val ROOT_FOLDER_NAME = stringPreferencesKey("root_folder_name")
        val READER_THEME = stringPreferencesKey("reader_theme")
        val FONT_SIZE_SP = intPreferencesKey("font_size_sp")
        val LINE_HEIGHT = floatPreferencesKey("line_height")
        val MARGIN_PX = intPreferencesKey("margin_px")
        val FONT_FAMILY = stringPreferencesKey("font_family")
        val FLOW_MODE = stringPreferencesKey("flow_mode")
        val DEFAULT_SPEED = floatPreferencesKey("default_playback_speed")
        val SKIP_BACK_SEC = intPreferencesKey("skip_back_seconds")
        val SKIP_FORWARD_SEC = intPreferencesKey("skip_forward_seconds")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val GITHUB_UPDATE_TOKEN = stringPreferencesKey("github_update_token")
        val SKIPPED_UPDATE_VERSION = stringPreferencesKey("skipped_update_version")
    }

    val preferences: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            rootFolderId = prefs[Keys.ROOT_FOLDER_ID],
            rootFolderName = prefs[Keys.ROOT_FOLDER_NAME],
            readerTheme = ReaderTheme.fromId(prefs[Keys.READER_THEME]),
            fontSizeSp = prefs[Keys.FONT_SIZE_SP] ?: 18,
            lineHeight = prefs[Keys.LINE_HEIGHT] ?: 1.55f,
            marginPx = prefs[Keys.MARGIN_PX] ?: 28,
            fontFamily = ReaderFontFamily.fromId(prefs[Keys.FONT_FAMILY]),
            flowMode = ReaderFlowMode.fromId(prefs[Keys.FLOW_MODE]),
            defaultPlaybackSpeed = prefs[Keys.DEFAULT_SPEED] ?: 1.0f,
            skipBackSeconds = prefs[Keys.SKIP_BACK_SEC] ?: 15,
            skipForwardSeconds = prefs[Keys.SKIP_FORWARD_SEC] ?: 30,
            keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: false,
            githubUpdateToken = prefs[Keys.GITHUB_UPDATE_TOKEN].orEmpty(),
            skippedUpdateVersion = prefs[Keys.SKIPPED_UPDATE_VERSION].orEmpty()
        )
    }

    suspend fun setRootFolder(folderId: String, folderName: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ROOT_FOLDER_ID] = folderId
            prefs[Keys.ROOT_FOLDER_NAME] = folderName
        }
    }

    suspend fun clearRootFolder() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.ROOT_FOLDER_ID)
            prefs.remove(Keys.ROOT_FOLDER_NAME)
        }
    }

    suspend fun updateReaderTheme(theme: ReaderTheme) {
        context.dataStore.edit { it[Keys.READER_THEME] = theme.id }
    }

    suspend fun updateFontSize(sizeSp: Int) {
        context.dataStore.edit { it[Keys.FONT_SIZE_SP] = sizeSp.coerceIn(12, 32) }
    }

    suspend fun updateLineHeight(lineHeight: Float) {
        context.dataStore.edit { it[Keys.LINE_HEIGHT] = lineHeight.coerceIn(1.1f, 2.4f) }
    }

    suspend fun updateFontFamily(family: ReaderFontFamily) {
        context.dataStore.edit { it[Keys.FONT_FAMILY] = family.id }
    }

    suspend fun updateFlowMode(flowMode: ReaderFlowMode) {
        context.dataStore.edit { it[Keys.FLOW_MODE] = flowMode.id }
    }

    suspend fun updateDefaultSpeed(speed: Float) {
        context.dataStore.edit { it[Keys.DEFAULT_SPEED] = speed.coerceIn(0.5f, 3.0f) }
    }

    suspend fun updateKeepScreenOn(enabled: Boolean) {
        context.dataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
    }

    suspend fun updateGithubToken(token: String) {
        context.dataStore.edit { it[Keys.GITHUB_UPDATE_TOKEN] = token.trim() }
    }

    suspend fun setSkippedUpdateVersion(versionName: String) {
        context.dataStore.edit { it[Keys.SKIPPED_UPDATE_VERSION] = versionName.trim() }
    }
}
