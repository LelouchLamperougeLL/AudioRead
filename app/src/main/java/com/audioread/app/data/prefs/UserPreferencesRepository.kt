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
import com.audioread.app.playback.VoiceAudioConfig
import com.audioread.app.playback.VoiceEqConfig
import com.audioread.app.playback.VoiceEqPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "audioread_prefs")

enum class ReaderTheme(
    val id: String,
    val label: String,
    val backgroundHex: String,
    val foregroundHex: String,
    val isDark: Boolean
) {
    // 6 Light Themes
    LIGHT("light", "Paper White", "#FAF8F5", "#1C1B1A", false),
    SEPIA("sepia", "Warm Sepia", "#F4ECD8", "#3B2F23", false),
    CREAM("cream", "Soft Cream", "#F8F3E8", "#2B2621", false),
    SOLARIZED_LIGHT("solarized_light", "Solarized", "#FDF6E3", "#3D4E54", false),
    SAGE_PAPER("sage_paper", "Mint Paper", "#EDF3EE", "#1E2D24", false),
    EINK("eink", "High Contrast", "#FFFFFF", "#000000", false),

    // 6 Dark Themes
    DARK("dark", "Charcoal", "#1C1D20", "#E4E1DA", true),
    AMOLED("amoled", "AMOLED", "#000000", "#D6D3CB", true),
    NORD("nord", "Nord Dusk", "#242933", "#D8DEE9", true),
    SUNSET("sunset", "Sunset", "#241918", "#EAD8CC", true),
    GRUVBOX("gruvbox", "Gruvbox", "#282828", "#EBDBB2", true),
    MIDNIGHT("midnight", "Midnight", "#0F141D", "#D6DFED", true);

    companion object {
        fun fromId(id: String?): ReaderTheme = entries.firstOrNull { it.id == id } ?: SEPIA

        fun fromIdOr(id: String?, fallback: ReaderTheme): ReaderTheme =
            entries.firstOrNull { it.id == id } ?: fallback

        fun lightThemes(): List<ReaderTheme> = entries.filter { !it.isDark }
        fun darkThemes(): List<ReaderTheme> = entries.filter { it.isDark }
    }
}

enum class ReaderFontFamily(val id: String, val label: String, val cssValue: String) {
    PUBLISHER("publisher", "Publisher", "inherit"),
    SERIF("serif", "Serif", "Georgia, 'Noto Serif', serif"),
    SANS("sans", "Sans-Serif", "system-ui, -apple-system, 'Roboto', sans-serif"),
    MONO("mono", "Monospace", "'JetBrains Mono', 'Roboto Mono', monospace");

    companion object {
        fun fromId(id: String?): ReaderFontFamily = entries.firstOrNull { it.id == id } ?: PUBLISHER
    }
}

enum class ReaderTextAlign(val id: String, val label: String, val cssValue: String) {
    PUBLISHER("publisher", "Publisher", "initial"),
    LEFT("left", "Left", "left"),
    JUSTIFY("justify", "Justified", "justify");

    companion object {
        fun fromId(id: String?): ReaderTextAlign = entries.firstOrNull { it.id == id } ?: PUBLISHER
    }
}

enum class ReaderFlowMode(val id: String, val label: String) {
    PAGINATED("paginated", "Paginated"),
    SCROLLED("scrolled", "Continuous Scroll");

    companion object {
        fun fromId(id: String?): ReaderFlowMode = entries.firstOrNull { it.id == id } ?: PAGINATED
    }
}

enum class AppThemeMode(val id: String, val label: String) {
    SYSTEM("system", "Follow System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark");

    companion object {
        fun fromId(id: String?): AppThemeMode = entries.firstOrNull { it.id == id } ?: DARK
    }
}

enum class AppSkin(
    val id: String,
    val label: String,
    val darkPreviewBg: Long,
    val darkPreviewCard: Long,
    val darkDefaultAccent: Long
) {
    OBSIDIAN_OLED("obsidian_oled", "Obsidian OLED", 0xFF000000, 0xFF12141A, 0xFFF0A68B),
    CLOTHBOUND_ESPRESSO("clothbound_espresso", "Clothbound Espresso", 0xFF161210, 0xFF241D19, 0xFFF2B8A2),
    MIDNIGHT_INK("midnight_ink", "Midnight Ink", 0xFF0E1117, 0xFF181E2A, 0xFFE4BE74),
    FOREST_FOLIO("forest_folio", "Forest Folio", 0xFF0D1512, 0xFF16231E, 0xFF94D3B6),
    NORDIC_SLATE("nordic_slate", "Nordic Slate", 0xFF1E222A, 0xFF292F3B, 0xFF88C0D0),
    TERRACOTTA_CLAY("terracotta_clay", "Terracotta Clay", 0xFF1B1412, 0xFF291F1C, 0xFFEE9B7B),
    MATERIAL_YOU("material_you", "Material You", 0xFF1A1C1E, 0xFF272A2E, 0xFF9ECAFF);

    companion object {
        fun fromId(id: String?): AppSkin = entries.firstOrNull { it.id == id } ?: OBSIDIAN_OLED
    }
}

enum class AccentSwatch(val id: String, val label: String, val colorArgb: Long?) {
    SKIN_DEFAULT("skin_default", "Skin Default", null),
    WARM_CORAL("warm_coral", "Warm Coral", 0xFFF0A68B),
    AMBER_GOLD("amber_gold", "Amber Gold", 0xFFE6BE6A),
    SAGE_MINT("sage_mint", "Sage Mint", 0xFF8FD1AD),
    OCEAN_TEAL("ocean_teal", "Ocean Teal", 0xFF7AD0D6),
    COBALT_SKY("cobalt_sky", "Cobalt Sky", 0xFF8CB4F8),
    IRIS_VIOLET("iris_violet", "Iris Violet", 0xFFBFA8F6),
    ROSE_CLAY("rose_clay", "Rose Clay", 0xFFE89EB8),
    CRIMSON_INK("crimson_ink", "Crimson", 0xFFEB7D7D),
    PURE_IVORY("pure_ivory", "Ivory", 0xFFF3EBDD);

    companion object {
        fun fromId(id: String?): AccentSwatch = entries.firstOrNull { it.id == id } ?: SKIN_DEFAULT
    }
}

enum class LibraryLayoutMode(val id: String, val label: String) {
    GRID("grid", "Grid layout"),
    LIST("list", "List layout"),
    FOLLOW_SYSTEM("follow_system", "Follow system");

    companion object {
        fun fromId(id: String?): LibraryLayoutMode = entries.firstOrNull { it.id == id } ?: GRID
    }
}

enum class LibraryGroupBy(val id: String, val label: String) {
    SERIES("series", "Series"),
    AUTHORS("authors", "Authors"),
    NONE("none", "Books"),
    STATUS("status", "Status");

    companion object {
        fun fromId(id: String?): LibraryGroupBy = entries.firstOrNull { it.id == id } ?: SERIES
    }
}

enum class LibrarySortBy(val id: String, val label: String) {
    LAST_USED("last_used", "Last opened"),
    NAME("name", "Title"),
    AUTHOR("author", "Author"),
    PROGRESS("progress", "Progress"),
    DURATION("duration", "Length");

    companion object {
        fun fromId(id: String?): LibrarySortBy = entries.firstOrNull { it.id == id } ?: LAST_USED
    }
}

enum class MiniPlayerStyle(val id: String, val label: String) {
    FLOATING("floating", "Floating player"),
    DOCKED("docked", "Docked bar");

    companion object {
        fun fromId(id: String?): MiniPlayerStyle = entries.firstOrNull { it.id == id } ?: FLOATING
    }
}

enum class PlayerBackgroundStyle(val id: String, val label: String) {
    COVER_GLOW("cover_glow", "Cover Glow"),
    COVER_BLUR("cover_blur", "Blurred Cover"),
    APP_BACKGROUND("app_background", "App Background");

    companion object {
        fun fromId(id: String?): PlayerBackgroundStyle = entries.firstOrNull { it.id == id } ?: COVER_GLOW
    }
}

enum class PlayButtonStyle(val id: String, val label: String) {
    MORPHING("morphing", "Rounded / Square"),
    CIRCLE("circle", "Circle"),
    ROUNDED_SQUARE("rounded_square", "Rounded Square");

    companion object {
        fun fromId(id: String?): PlayButtonStyle = entries.firstOrNull { it.id == id } ?: MORPHING
    }
}

enum class RewindButtonStyle(val id: String, val label: String) {
    ROUNDED("rounded", "Rounded"),
    CLASSIC("classic", "Classic");

    companion object {
        fun fromId(id: String?): RewindButtonStyle = entries.firstOrNull { it.id == id } ?: ROUNDED
    }
}

enum class ReaderPageAnimation(val id: String, val label: String) {
    PAGE_FLIP("page_flip", "Page Flip"),
    SLIDE("slide", "Slide"),
    FADE("fade", "Fade"),
    NONE("none", "Instant");

    companion object {
        fun fromId(id: String?): ReaderPageAnimation = entries.firstOrNull { it.id == id } ?: PAGE_FLIP
    }
}

enum class ReadingMode(val id: String, val label: String) {
    READ_ONLY("read_only", "Read Only"),
    READ_AUDIO("read_audio", "Read + Audio"),
    AUDIO_ONLY("audio_only", "Audio Only");

    companion object {
        fun fromId(id: String?): ReadingMode = entries.firstOrNull { it.id == id } ?: READ_AUDIO
    }
}

@Serializable
data class LocalLibraryFolder(
    val treeUri: String,
    val displayName: String
)

data class UserPreferences(
    val rootFolderId: String? = null,
    val rootFolderName: String? = null,
    val localLibraryFolders: List<LocalLibraryFolder> = emptyList(),
    val readingMode: ReadingMode = ReadingMode.READ_AUDIO,
    // Reader
    val readerTheme: ReaderTheme = ReaderTheme.SEPIA,
    val readerAutoDayNight: Boolean = false,
    val readerDayTheme: ReaderTheme = ReaderTheme.SEPIA,
    val readerNightTheme: ReaderTheme = ReaderTheme.DARK,
    val readerBrightness: Float = -1f, // < 0f = follow system brightness
    val fontSizeSp: Int = 18,
    val lineHeight: Float = 1.55f,
    val paragraphSpacingEm: Float = 0.65f,
    val marginPx: Int = 28,
    val fontFamily: ReaderFontFamily = ReaderFontFamily.PUBLISHER,
    val readerTextAlign: ReaderTextAlign = ReaderTextAlign.PUBLISHER,
    val readerHyphenation: Boolean = true,
    val flowMode: ReaderFlowMode = ReaderFlowMode.PAGINATED,
    val readerPageAnimation: ReaderPageAnimation = ReaderPageAnimation.PAGE_FLIP,
    val autoScrollSpeedPxPerSec: Int = 45,
    val keepScreenOn: Boolean = false,
    // App Appearance
    val appThemeMode: AppThemeMode = AppThemeMode.DARK,
    val appSkin: AppSkin = AppSkin.OBSIDIAN_OLED,
    val accentSwatch: AccentSwatch = AccentSwatch.SKIN_DEFAULT,
    // Library UI Appearance
    val libraryLayoutMode: LibraryLayoutMode = LibraryLayoutMode.GRID,
    val libraryGridColumns: Int = 0, // 0 = Auto
    val libraryGroupBy: LibraryGroupBy = LibraryGroupBy.SERIES,
    val librarySortBy: LibrarySortBy = LibrarySortBy.LAST_USED,
    val libraryThenSortBy: LibrarySortBy = LibrarySortBy.NAME,
    val miniPlayerStyle: MiniPlayerStyle = MiniPlayerStyle.FLOATING,
    val showSpeedAdjustedTime: Boolean = true,
    // Player UI Appearance
    val playerBackgroundStyle: PlayerBackgroundStyle = PlayerBackgroundStyle.COVER_GLOW,
    val playButtonStyle: PlayButtonStyle = PlayButtonStyle.MORPHING,
    val rewindButtonStyle: RewindButtonStyle = RewindButtonStyle.ROUNDED,
    val showPlayerVolumeControl: Boolean = true,
    val showChapterNumbers: Boolean = false,
    // Playback
    val defaultPlaybackSpeed: Float = 1.0f,
    val skipBackSeconds: Int = 20,
    val skipForwardSeconds: Int = 30,
    val autoRewindSeconds: Int = 2,
    val shakeToExtendSleep: Boolean = true,
    // Voice EQ & DSP
    val eqEnabled: Boolean = false,
    val eqPreset: VoiceEqPreset = VoiceEqPreset.OFF,
    val eqBandGainsDb: List<Float> = VoiceEqConfig.ZERO_GAINS,
    val voiceLevelerEnabled: Boolean = false,
    val volumeBoostDb: Float = 0f,
    val skipSilenceEnabled: Boolean = false,
    val monoMixdownEnabled: Boolean = false,
    // Updates & Auth
    val githubUpdateToken: String = "",
    val skippedUpdateVersion: String = "",
    val driveSignedOut: Boolean = false,
    // Reader Highlights
    val lastHighlightStyle: String = "SOLID",
    val lastHighlightColor: String = "YELLOW",
    // Read aloud (book narration sync + text-to-speech)
    val ttsVoiceKey: String = "",
    val ttsSpeed: Float = 1.0f,
    val ttsFavoriteVoices: Set<String> = emptySet(),
    val readAloudFontSp: Int = 18,
    val readAloudFollowText: Boolean = true,
    val openAiTtsBaseUrl: String = "",
    val openAiTtsApiKey: String = "",
    val openAiTtsModel: String = "",
    val openAiTtsVoices: String = ""
) {
    fun toVoiceAudioConfig(): VoiceAudioConfig = VoiceAudioConfig(
        eqEnabled = eqEnabled,
        preset = eqPreset,
        bandGainsDb = eqBandGainsDb,
        voiceLevelerEnabled = voiceLevelerEnabled,
        volumeBoostDb = volumeBoostDb,
        skipSilenceEnabled = skipSilenceEnabled,
        monoMixdownEnabled = monoMixdownEnabled
    )
}

class UserPreferencesRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private object Keys {
        val ROOT_FOLDER_ID = stringPreferencesKey("root_folder_id")
        val ROOT_FOLDER_NAME = stringPreferencesKey("root_folder_name")
        val LOCAL_LIBRARY_FOLDERS = stringPreferencesKey("local_library_folders")
        val READING_MODE = stringPreferencesKey("reading_mode")
        val READER_THEME = stringPreferencesKey("reader_theme")
        val READER_AUTO_DAY_NIGHT = booleanPreferencesKey("reader_auto_day_night")
        val READER_DAY_THEME = stringPreferencesKey("reader_day_theme")
        val READER_NIGHT_THEME = stringPreferencesKey("reader_night_theme")
        val READER_BRIGHTNESS = floatPreferencesKey("reader_brightness")
        val FONT_SIZE_SP = intPreferencesKey("font_size_sp")
        val LINE_HEIGHT = floatPreferencesKey("line_height")
        val PARAGRAPH_SPACING_EM = floatPreferencesKey("paragraph_spacing_em")
        val MARGIN_PX = intPreferencesKey("margin_px")
        val FONT_FAMILY = stringPreferencesKey("font_family")
        val READER_TEXT_ALIGN = stringPreferencesKey("reader_text_align")
        val READER_HYPHENATION = booleanPreferencesKey("reader_hyphenation")
        val FLOW_MODE = stringPreferencesKey("flow_mode")
        val READER_PAGE_ANIMATION = stringPreferencesKey("reader_page_animation")
        val AUTO_SCROLL_SPEED_PX = intPreferencesKey("auto_scroll_speed_px")
        val DEFAULT_SPEED = floatPreferencesKey("default_playback_speed")
        val SKIP_BACK_SEC = intPreferencesKey("skip_back_seconds")
        val SKIP_FORWARD_SEC = intPreferencesKey("skip_forward_seconds")
        val AUTO_REWIND_SEC = intPreferencesKey("auto_rewind_seconds")
        val SHAKE_EXTEND_SLEEP = booleanPreferencesKey("shake_to_extend_sleep")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val GITHUB_UPDATE_TOKEN = stringPreferencesKey("github_update_token")
        val SKIPPED_UPDATE_VERSION = stringPreferencesKey("skipped_update_version")
        val DRIVE_SIGNED_OUT = booleanPreferencesKey("drive_signed_out")
        val LAST_HIGHLIGHT_STYLE = stringPreferencesKey("last_highlight_style")
        val LAST_HIGHLIGHT_COLOR = stringPreferencesKey("last_highlight_color")

        val APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
        val APP_SKIN = stringPreferencesKey("app_skin")
        val ACCENT_SWATCH = stringPreferencesKey("accent_swatch")

        val LIBRARY_LAYOUT_MODE = stringPreferencesKey("library_layout_mode")
        val LIBRARY_GRID_COLUMNS = intPreferencesKey("library_grid_columns")
        val LIBRARY_GROUP_BY = stringPreferencesKey("library_group_by")
        val LIBRARY_SORT_BY = stringPreferencesKey("library_sort_by")
        val LIBRARY_THEN_SORT_BY = stringPreferencesKey("library_then_sort_by")
        val MINI_PLAYER_STYLE = stringPreferencesKey("mini_player_style")
        val SHOW_SPEED_ADJUSTED_TIME = booleanPreferencesKey("show_speed_adjusted_time")

        val PLAYER_BACKGROUND_STYLE = stringPreferencesKey("player_background_style")
        val PLAY_BUTTON_STYLE = stringPreferencesKey("play_button_style")
        val REWIND_BUTTON_STYLE = stringPreferencesKey("rewind_button_style")
        val SHOW_PLAYER_VOLUME_CONTROL = booleanPreferencesKey("show_player_volume_control")
        val SHOW_CHAPTER_NUMBERS = booleanPreferencesKey("show_chapter_numbers")

        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_PRESET = stringPreferencesKey("eq_preset")
        val EQ_BAND_GAINS = stringPreferencesKey("eq_band_gains")
        val VOICE_LEVELER_ENABLED = booleanPreferencesKey("voice_leveler_enabled")
        val VOLUME_BOOST_DB = floatPreferencesKey("volume_boost_db")
        val SKIP_SILENCE_ENABLED = booleanPreferencesKey("skip_silence_enabled")
        val MONO_MIXDOWN_ENABLED = booleanPreferencesKey("mono_mixdown_enabled")

        val TTS_VOICE_KEY = stringPreferencesKey("tts_voice_key")
        val TTS_SPEED = floatPreferencesKey("tts_speed")
        val TTS_FAVORITE_VOICES = stringPreferencesKey("tts_favorite_voices")
        val READ_ALOUD_FONT_SP = intPreferencesKey("read_aloud_font_sp")
        val READ_ALOUD_FOLLOW_TEXT = booleanPreferencesKey("read_aloud_follow_text")
        val OPENAI_TTS_BASE_URL = stringPreferencesKey("openai_tts_base_url")
        val OPENAI_TTS_API_KEY = stringPreferencesKey("openai_tts_api_key")
        val OPENAI_TTS_MODEL = stringPreferencesKey("openai_tts_model")
        val OPENAI_TTS_VOICES = stringPreferencesKey("openai_tts_voices")
    }

    val preferences: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        UserPreferences(
            rootFolderId = prefs[Keys.ROOT_FOLDER_ID],
            rootFolderName = prefs[Keys.ROOT_FOLDER_NAME],
            localLibraryFolders = prefs[Keys.LOCAL_LIBRARY_FOLDERS]?.let { raw ->
                runCatching { json.decodeFromString<List<LocalLibraryFolder>>(raw) }.getOrNull()
            }.orEmpty(),
            readingMode = ReadingMode.fromId(prefs[Keys.READING_MODE]),
            readerTheme = ReaderTheme.fromId(prefs[Keys.READER_THEME]),
            readerAutoDayNight = prefs[Keys.READER_AUTO_DAY_NIGHT] ?: false,
            readerDayTheme = ReaderTheme.fromIdOr(prefs[Keys.READER_DAY_THEME], ReaderTheme.SEPIA),
            readerNightTheme = ReaderTheme.fromIdOr(prefs[Keys.READER_NIGHT_THEME], ReaderTheme.DARK),
            readerBrightness = (prefs[Keys.READER_BRIGHTNESS] ?: -1f).let {
                if (it < 0f) -1f else it.coerceIn(0.02f, 1.0f)
            },
            fontSizeSp = prefs[Keys.FONT_SIZE_SP] ?: 18,
            lineHeight = (prefs[Keys.LINE_HEIGHT] ?: 1.55f).coerceIn(1.1f, 2.4f),
            paragraphSpacingEm = (prefs[Keys.PARAGRAPH_SPACING_EM] ?: 0.65f).coerceIn(0.0f, 2.0f),
            marginPx = (prefs[Keys.MARGIN_PX] ?: 28).coerceIn(8, 64),
            fontFamily = ReaderFontFamily.fromId(prefs[Keys.FONT_FAMILY]),
            readerTextAlign = ReaderTextAlign.fromId(prefs[Keys.READER_TEXT_ALIGN]),
            readerHyphenation = prefs[Keys.READER_HYPHENATION] ?: true,
            flowMode = ReaderFlowMode.fromId(prefs[Keys.FLOW_MODE]),
            readerPageAnimation = ReaderPageAnimation.fromId(prefs[Keys.READER_PAGE_ANIMATION]),
            autoScrollSpeedPxPerSec = (prefs[Keys.AUTO_SCROLL_SPEED_PX] ?: 45).coerceIn(15, 160),
            keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: false,
            appThemeMode = AppThemeMode.fromId(prefs[Keys.APP_THEME_MODE]),
            appSkin = AppSkin.fromId(prefs[Keys.APP_SKIN]),
            accentSwatch = AccentSwatch.fromId(prefs[Keys.ACCENT_SWATCH]),
            libraryLayoutMode = LibraryLayoutMode.fromId(prefs[Keys.LIBRARY_LAYOUT_MODE]),
            libraryGridColumns = (prefs[Keys.LIBRARY_GRID_COLUMNS] ?: 0).coerceIn(0, 5),
            libraryGroupBy = LibraryGroupBy.fromId(prefs[Keys.LIBRARY_GROUP_BY]),
            librarySortBy = LibrarySortBy.fromId(prefs[Keys.LIBRARY_SORT_BY]),
            libraryThenSortBy = LibrarySortBy.fromId(prefs[Keys.LIBRARY_THEN_SORT_BY] ?: LibrarySortBy.NAME.id),
            miniPlayerStyle = MiniPlayerStyle.fromId(prefs[Keys.MINI_PLAYER_STYLE]),
            showSpeedAdjustedTime = prefs[Keys.SHOW_SPEED_ADJUSTED_TIME] ?: true,
            playerBackgroundStyle = PlayerBackgroundStyle.fromId(prefs[Keys.PLAYER_BACKGROUND_STYLE]),
            playButtonStyle = PlayButtonStyle.fromId(prefs[Keys.PLAY_BUTTON_STYLE]),
            rewindButtonStyle = RewindButtonStyle.fromId(prefs[Keys.REWIND_BUTTON_STYLE]),
            showPlayerVolumeControl = prefs[Keys.SHOW_PLAYER_VOLUME_CONTROL] ?: true,
            showChapterNumbers = prefs[Keys.SHOW_CHAPTER_NUMBERS] ?: false,
            defaultPlaybackSpeed = prefs[Keys.DEFAULT_SPEED] ?: 1.0f,
            skipBackSeconds = (prefs[Keys.SKIP_BACK_SEC] ?: 20).coerceIn(5, 60),
            skipForwardSeconds = (prefs[Keys.SKIP_FORWARD_SEC] ?: 30).coerceIn(5, 60),
            autoRewindSeconds = (prefs[Keys.AUTO_REWIND_SEC] ?: 2).coerceIn(0, 30),
            shakeToExtendSleep = prefs[Keys.SHAKE_EXTEND_SLEEP] ?: true,
            eqEnabled = prefs[Keys.EQ_ENABLED] ?: false,
            eqPreset = VoiceEqPreset.fromId(prefs[Keys.EQ_PRESET]),
            eqBandGainsDb = VoiceEqConfig.parseBandGains(prefs[Keys.EQ_BAND_GAINS]),
            voiceLevelerEnabled = prefs[Keys.VOICE_LEVELER_ENABLED] ?: false,
            volumeBoostDb = VoiceEqConfig.clampBoostDb(prefs[Keys.VOLUME_BOOST_DB] ?: 0f),
            skipSilenceEnabled = prefs[Keys.SKIP_SILENCE_ENABLED] ?: false,
            monoMixdownEnabled = prefs[Keys.MONO_MIXDOWN_ENABLED] ?: false,
            githubUpdateToken = prefs[Keys.GITHUB_UPDATE_TOKEN].orEmpty(),
            skippedUpdateVersion = prefs[Keys.SKIPPED_UPDATE_VERSION].orEmpty(),
            driveSignedOut = prefs[Keys.DRIVE_SIGNED_OUT] ?: false,
            lastHighlightStyle = prefs[Keys.LAST_HIGHLIGHT_STYLE] ?: "SOLID",
            lastHighlightColor = prefs[Keys.LAST_HIGHLIGHT_COLOR] ?: "YELLOW",
            ttsVoiceKey = prefs[Keys.TTS_VOICE_KEY].orEmpty(),
            ttsSpeed = (prefs[Keys.TTS_SPEED] ?: 1.0f).coerceIn(0.5f, 3.0f),
            ttsFavoriteVoices = prefs[Keys.TTS_FAVORITE_VOICES].orEmpty()
                .split('\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
            readAloudFontSp = (prefs[Keys.READ_ALOUD_FONT_SP] ?: 18).coerceIn(12, 32),
            readAloudFollowText = prefs[Keys.READ_ALOUD_FOLLOW_TEXT] ?: true,
            openAiTtsBaseUrl = prefs[Keys.OPENAI_TTS_BASE_URL].orEmpty(),
            openAiTtsApiKey = prefs[Keys.OPENAI_TTS_API_KEY].orEmpty(),
            openAiTtsModel = prefs[Keys.OPENAI_TTS_MODEL].orEmpty(),
            openAiTtsVoices = prefs[Keys.OPENAI_TTS_VOICES].orEmpty()
        )
    }

    suspend fun updateTtsVoiceKey(key: String) {
        context.dataStore.edit { it[Keys.TTS_VOICE_KEY] = key }
    }

    suspend fun updateTtsSpeed(speed: Float) {
        context.dataStore.edit { it[Keys.TTS_SPEED] = speed.coerceIn(0.5f, 3.0f) }
    }

    suspend fun toggleTtsFavoriteVoice(key: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.TTS_FAVORITE_VOICES].orEmpty()
                .split('\n').map { it.trim() }.filter { it.isNotEmpty() }.toMutableSet()
            if (!current.add(key)) current.remove(key)
            prefs[Keys.TTS_FAVORITE_VOICES] = current.sorted().joinToString("\n")
        }
    }

    suspend fun updateReadAloudFontSp(sp: Int) {
        context.dataStore.edit { it[Keys.READ_ALOUD_FONT_SP] = sp.coerceIn(12, 32) }
    }

    suspend fun updateReadAloudFollowText(enabled: Boolean) {
        context.dataStore.edit { it[Keys.READ_ALOUD_FOLLOW_TEXT] = enabled }
    }

    suspend fun updateOpenAiTtsConfig(baseUrl: String, apiKey: String, model: String, voices: String) {
        context.dataStore.edit {
            it[Keys.OPENAI_TTS_BASE_URL] = baseUrl.trim()
            it[Keys.OPENAI_TTS_API_KEY] = apiKey.trim()
            it[Keys.OPENAI_TTS_MODEL] = model.trim()
            it[Keys.OPENAI_TTS_VOICES] = voices.trim()
        }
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

    suspend fun addLocalLibraryFolder(treeUri: String, displayName: String) {
        val cleanUri = treeUri.trim()
        if (cleanUri.isBlank()) return
        val label = displayName.trim().ifBlank { "Local Books" }
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.LOCAL_LIBRARY_FOLDERS]?.let { raw ->
                runCatching { json.decodeFromString<List<LocalLibraryFolder>>(raw) }.getOrNull()
            }.orEmpty().filterNot { it.treeUri == cleanUri }
            val updated = current + LocalLibraryFolder(treeUri = cleanUri, displayName = label)
            prefs[Keys.LOCAL_LIBRARY_FOLDERS] = json.encodeToString(updated)
        }
    }

    suspend fun removeLocalLibraryFolder(treeUri: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.LOCAL_LIBRARY_FOLDERS]?.let { raw ->
                runCatching { json.decodeFromString<List<LocalLibraryFolder>>(raw) }.getOrNull()
            }.orEmpty()
            val updated = current.filterNot { it.treeUri == treeUri }
            prefs[Keys.LOCAL_LIBRARY_FOLDERS] = json.encodeToString(updated)
        }
    }

    suspend fun updateReadingMode(mode: ReadingMode) {
        context.dataStore.edit { it[Keys.READING_MODE] = mode.id }
    }

    suspend fun updateReaderPageAnimation(animation: ReaderPageAnimation) {
        context.dataStore.edit { it[Keys.READER_PAGE_ANIMATION] = animation.id }
    }

    suspend fun updateReaderTheme(theme: ReaderTheme) {
        context.dataStore.edit {
            it[Keys.READER_THEME] = theme.id
            if (theme.isDark) {
                it[Keys.READER_NIGHT_THEME] = theme.id
            } else {
                it[Keys.READER_DAY_THEME] = theme.id
            }
        }
    }

    suspend fun updateReaderAutoDayNight(enabled: Boolean) {
        context.dataStore.edit { it[Keys.READER_AUTO_DAY_NIGHT] = enabled }
    }

    suspend fun updateReaderDayTheme(theme: ReaderTheme) {
        context.dataStore.edit { it[Keys.READER_DAY_THEME] = theme.id }
    }

    suspend fun updateReaderNightTheme(theme: ReaderTheme) {
        context.dataStore.edit { it[Keys.READER_NIGHT_THEME] = theme.id }
    }

    suspend fun updateReaderBrightness(brightness: Float) {
        context.dataStore.edit {
            it[Keys.READER_BRIGHTNESS] = if (brightness < 0f) -1f else brightness.coerceIn(0.02f, 1.0f)
        }
    }

    suspend fun updateFontSize(sizeSp: Int) {
        context.dataStore.edit { it[Keys.FONT_SIZE_SP] = sizeSp.coerceIn(12, 32) }
    }

    suspend fun updateLineHeight(lineHeight: Float) {
        context.dataStore.edit { it[Keys.LINE_HEIGHT] = lineHeight.coerceIn(1.1f, 2.4f) }
    }

    suspend fun updateParagraphSpacing(spacingEm: Float) {
        context.dataStore.edit { it[Keys.PARAGRAPH_SPACING_EM] = spacingEm.coerceIn(0.0f, 2.0f) }
    }

    suspend fun updateMarginPx(marginPx: Int) {
        context.dataStore.edit { it[Keys.MARGIN_PX] = marginPx.coerceIn(8, 64) }
    }

    suspend fun updateFontFamily(family: ReaderFontFamily) {
        context.dataStore.edit { it[Keys.FONT_FAMILY] = family.id }
    }

    suspend fun updateReaderTextAlign(align: ReaderTextAlign) {
        context.dataStore.edit { it[Keys.READER_TEXT_ALIGN] = align.id }
    }

    suspend fun updateReaderHyphenation(enabled: Boolean) {
        context.dataStore.edit { it[Keys.READER_HYPHENATION] = enabled }
    }

    suspend fun updateFlowMode(flowMode: ReaderFlowMode) {
        context.dataStore.edit { it[Keys.FLOW_MODE] = flowMode.id }
    }

    suspend fun updateAutoScrollSpeed(pxPerSec: Int) {
        context.dataStore.edit { it[Keys.AUTO_SCROLL_SPEED_PX] = pxPerSec.coerceIn(15, 160) }
    }

    suspend fun updateKeepScreenOn(enabled: Boolean) {
        context.dataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
    }

    suspend fun updateAppThemeMode(mode: AppThemeMode) {
        context.dataStore.edit { it[Keys.APP_THEME_MODE] = mode.id }
    }

    suspend fun updateAppSkin(skin: AppSkin) {
        context.dataStore.edit { it[Keys.APP_SKIN] = skin.id }
    }

    suspend fun updateAccentSwatch(swatch: AccentSwatch) {
        context.dataStore.edit { it[Keys.ACCENT_SWATCH] = swatch.id }
    }

    suspend fun updateLibraryLayoutMode(mode: LibraryLayoutMode) {
        context.dataStore.edit { it[Keys.LIBRARY_LAYOUT_MODE] = mode.id }
    }

    suspend fun updateLibraryGridColumns(columns: Int) {
        context.dataStore.edit { it[Keys.LIBRARY_GRID_COLUMNS] = if (columns <= 0) 0 else columns.coerceIn(2, 5) }
    }

    suspend fun updateLibraryGroupBy(groupBy: LibraryGroupBy) {
        context.dataStore.edit { it[Keys.LIBRARY_GROUP_BY] = groupBy.id }
    }

    suspend fun updateLibrarySortBy(sortBy: LibrarySortBy) {
        context.dataStore.edit { it[Keys.LIBRARY_SORT_BY] = sortBy.id }
    }

    suspend fun updateLibraryThenSortBy(sortBy: LibrarySortBy) {
        context.dataStore.edit { it[Keys.LIBRARY_THEN_SORT_BY] = sortBy.id }
    }

    suspend fun updateMiniPlayerStyle(style: MiniPlayerStyle) {
        context.dataStore.edit { it[Keys.MINI_PLAYER_STYLE] = style.id }
    }

    suspend fun updateShowSpeedAdjustedTime(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_SPEED_ADJUSTED_TIME] = enabled }
    }

    suspend fun updatePlayerBackgroundStyle(style: PlayerBackgroundStyle) {
        context.dataStore.edit { it[Keys.PLAYER_BACKGROUND_STYLE] = style.id }
    }

    suspend fun updatePlayButtonStyle(style: PlayButtonStyle) {
        context.dataStore.edit { it[Keys.PLAY_BUTTON_STYLE] = style.id }
    }

    suspend fun updateRewindButtonStyle(style: RewindButtonStyle) {
        context.dataStore.edit { it[Keys.REWIND_BUTTON_STYLE] = style.id }
    }

    suspend fun updateShowPlayerVolumeControl(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_PLAYER_VOLUME_CONTROL] = enabled }
    }

    suspend fun updateShowChapterNumbers(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_CHAPTER_NUMBERS] = enabled }
    }

    suspend fun updateDefaultSpeed(speed: Float) {
        context.dataStore.edit { it[Keys.DEFAULT_SPEED] = speed.coerceIn(0.5f, 3.0f) }
    }

    suspend fun updateSkipBackSeconds(seconds: Int) {
        context.dataStore.edit { it[Keys.SKIP_BACK_SEC] = seconds.coerceIn(5, 60) }
    }

    suspend fun updateSkipForwardSeconds(seconds: Int) {
        context.dataStore.edit { it[Keys.SKIP_FORWARD_SEC] = seconds.coerceIn(5, 60) }
    }

    suspend fun updateAutoRewindSeconds(seconds: Int) {
        context.dataStore.edit { it[Keys.AUTO_REWIND_SEC] = seconds.coerceIn(0, 30) }
    }

    suspend fun updateShakeToExtendSleep(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHAKE_EXTEND_SLEEP] = enabled }
    }

    suspend fun updateEqEnabled(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.EQ_ENABLED] = enabled
            if (enabled && VoiceEqPreset.fromId(it[Keys.EQ_PRESET]) == VoiceEqPreset.OFF) {
                val preset = VoiceEqPreset.VOICE_CLARITY
                it[Keys.EQ_PRESET] = preset.id
                it[Keys.EQ_BAND_GAINS] = VoiceEqConfig.serializeBandGains(preset.defaultGainsDb)
            }
        }
    }

    suspend fun applyVoiceEqPreset(preset: VoiceEqPreset) {
        context.dataStore.edit {
            it[Keys.EQ_PRESET] = preset.id
            if (preset == VoiceEqPreset.OFF) {
                it[Keys.EQ_ENABLED] = false
                it[Keys.EQ_BAND_GAINS] = VoiceEqConfig.serializeBandGains(VoiceEqConfig.ZERO_GAINS)
            } else if (preset != VoiceEqPreset.CUSTOM) {
                it[Keys.EQ_ENABLED] = true
                it[Keys.EQ_BAND_GAINS] = VoiceEqConfig.serializeBandGains(preset.defaultGainsDb)
            } else {
                it[Keys.EQ_ENABLED] = true
            }
        }
    }

    suspend fun updateCustomEqBand(bandIndex: Int, gainDb: Float) {
        if (bandIndex !in 0 until VoiceEqConfig.BAND_COUNT) return
        val clamped = VoiceEqConfig.clampGainDb(gainDb)
        context.dataStore.edit {
            val current = VoiceEqConfig.parseBandGains(it[Keys.EQ_BAND_GAINS]).toMutableList()
            current[bandIndex] = clamped
            it[Keys.EQ_BAND_GAINS] = VoiceEqConfig.serializeBandGains(current)
            it[Keys.EQ_PRESET] = VoiceEqPreset.CUSTOM.id
            it[Keys.EQ_ENABLED] = true
        }
    }

    suspend fun updateVoiceLevelerEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.VOICE_LEVELER_ENABLED] = enabled }
    }

    suspend fun updateVolumeBoostDb(boostDb: Float) {
        context.dataStore.edit { it[Keys.VOLUME_BOOST_DB] = VoiceEqConfig.clampBoostDb(boostDb) }
    }

    suspend fun updateSkipSilenceEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SKIP_SILENCE_ENABLED] = enabled }
    }

    suspend fun updateMonoMixdownEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.MONO_MIXDOWN_ENABLED] = enabled }
    }

    suspend fun updateGithubToken(token: String) {
        context.dataStore.edit { it[Keys.GITHUB_UPDATE_TOKEN] = token.trim() }
    }

    suspend fun setSkippedUpdateVersion(versionName: String) {
        context.dataStore.edit { it[Keys.SKIPPED_UPDATE_VERSION] = versionName.trim() }
    }

    suspend fun updateDriveSignedOut(signedOut: Boolean) {
        context.dataStore.edit { it[Keys.DRIVE_SIGNED_OUT] = signedOut }
    }

    suspend fun updateLastHighlightStyle(style: String) {
        context.dataStore.edit { it[Keys.LAST_HIGHLIGHT_STYLE] = style }
    }

    suspend fun updateLastHighlightColor(color: String) {
        context.dataStore.edit { it[Keys.LAST_HIGHLIGHT_COLOR] = color }
    }
}
