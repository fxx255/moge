package com.moge.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.moge.app.domain.SolveMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** 外观：跟随系统 / 方格本（日间）/ 黑板（夜间）。 */
enum class Appearance { SYSTEM, PAPER, CHALK }

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * 非敏感偏好快照。模型地址、密钥与识题模型选择在加密的
 * [com.moge.app.data.credential.AiCredentialStore] 里，不在这里。
 */
data class UserSettings(
    val appearance: Appearance = Appearance.SYSTEM,
    val interfaceLanguage: AppLanguage = AppLanguage.SIMPLIFIED_CHINESE,
    val answerLanguage: AppLanguage = AppLanguage.SIMPLIFIED_CHINESE,
    val font: AppFont = AppFont.SYSTEM,
    val bodyTextSizeSp: Int = DisplaySettings.DEFAULT_BODY_TEXT_SIZE_SP,
    val uiScalePercent: Int = DisplaySettings.DEFAULT_UI_SCALE_PERCENT,
    val listMarkers: ListMarkerSettings = ListMarkerSettings(),
    val defaultSolveMode: SolveMode = SolveMode.DETAILED,
    val webSearchEnabled: Boolean = false,
    /** 提示词里对用户的称呼；空串表示不称呼。 */
    val nickname: String = "",
    /** 只影响展示：完整解答仍然生成并保存在本机。 */
    val answerFirst: Boolean = false,
    val keepScreenOnInConversation: Boolean = false,
    val autoResumeOnNetworkLoss: Boolean = false,
    val questionPhotoPreprocessing: Boolean = true,
    val historyAutoCleanupEnabled: Boolean = true,
    val historyRetentionDays: Int = DEFAULT_HISTORY_RETENTION_DAYS,
    val exportPaper: ExportPaperPreferences = ExportPaperPreferences(),
) {
    companion object {
        const val DEFAULT_HISTORY_RETENTION_DAYS = 7
        const val MAX_HISTORY_RETENTION_DAYS = 365
    }
}

@Singleton
class SettingsRepository internal constructor(private val store: DataStore<Preferences>) {
    @Inject constructor(@ApplicationContext context: Context) : this(context.settingsDataStore)

    val settings: Flow<UserSettings> = store.data.map(::readSettings)

    internal val themedSettings: Flow<ThemedSettings> = store.data.map { prefs ->
        ThemedSettings(
            readSettings(prefs),
            ThemePreferences(ThemeStyle.fromPreference(prefs[KEY_THEME_STYLE]),
                ThemeContrast.fromPreference(prefs[KEY_THEME_CONTRAST])),
        )
    }.catch { error ->
        if (error !is IOException) throw error
        emit(ThemedSettings(UserSettings(), ThemePreferences()))
    }

    private fun readSettings(prefs: Preferences): UserSettings =
        UserSettings(
            interfaceLanguage = AppLanguage.fromName(prefs[KEY_INTERFACE_LANGUAGE]),
            answerLanguage = AppLanguage.fromName(prefs[KEY_ANSWER_LANGUAGE]),
            font = AppFont.fromName(prefs[KEY_FONT]),
            bodyTextSizeSp = (prefs[KEY_BODY_TEXT_SIZE] ?: DisplaySettings.DEFAULT_BODY_TEXT_SIZE_SP)
                .coerceIn(DisplaySettings.bodyTextSizeRange),
            uiScalePercent = (prefs[KEY_UI_SCALE] ?: DisplaySettings.DEFAULT_UI_SCALE_PERCENT)
                .coerceIn(DisplaySettings.uiScaleRange),
            listMarkers = ListMarkerSettings(
                style = ListMarkerStyle.fromName(prefs[KEY_LIST_MARKER_STYLE]),
                sizePercent = prefs[KEY_LIST_MARKER_SIZE] ?: 100,
                strokePercent = prefs[KEY_LIST_MARKER_STROKE] ?: 100,
                indentPercent = prefs[KEY_LIST_MARKER_INDENT] ?: 100,
            ).normalized(),
            appearance = prefs[KEY_APPEARANCE]
                ?.let { name -> Appearance.entries.firstOrNull { it.name == name } }
                ?: Appearance.SYSTEM,
            defaultSolveMode = SolveMode.fromName(prefs[KEY_SOLVE_MODE]) ?: SolveMode.DETAILED,
            webSearchEnabled = prefs[KEY_WEB_SEARCH] ?: false,
            nickname = prefs[KEY_NICKNAME].orEmpty(),
            answerFirst = prefs[KEY_ANSWER_FIRST] ?: false,
            keepScreenOnInConversation = prefs[KEY_KEEP_SCREEN_ON] ?: false,
            autoResumeOnNetworkLoss = prefs[KEY_AUTO_RESUME_NETWORK] ?: false,
            questionPhotoPreprocessing = prefs[KEY_QUESTION_PHOTO_PREPROCESSING] ?: true,
            historyAutoCleanupEnabled = prefs[KEY_HISTORY_AUTO_CLEANUP] ?: true,
            exportPaper = ExportPaperPreferences(ExportPaperTheme.fromPreference(prefs[KEY_EXPORT_PAPER]),
                prefs[KEY_EXPORT_NIGHT] ?: false),
            historyRetentionDays = (prefs[KEY_HISTORY_RETENTION_DAYS] ?: UserSettings.DEFAULT_HISTORY_RETENTION_DAYS)
                .coerceIn(1, UserSettings.MAX_HISTORY_RETENTION_DAYS),
        )
    val appearance: Flow<Appearance> = settings.map { it.appearance }

    /** 一次性读取当前快照，供模型客户端、生成管理器等非 UI 调用方使用。 */
    suspend fun current(): UserSettings = settings.first()

    suspend fun setExportPaper(paper: ExportPaperPreferences) {
        store.edit {
            it[KEY_EXPORT_PAPER] = paper.theme.key
            it[KEY_EXPORT_NIGHT] = paper.night
        }
    }

    suspend fun setAppearance(value: Appearance) {
        store.edit { it[KEY_APPEARANCE] = value.name }
    }

    internal suspend fun setThemeStyle(value: ThemeStyle) {
        store.edit { it[KEY_THEME_STYLE] = value.preference }
    }

    internal suspend fun setThemeContrast(value: ThemeContrast) {
        store.edit { it[KEY_THEME_CONTRAST] = value.preference }
    }

    suspend fun setInterfaceLanguage(value: AppLanguage) {
        store.edit { it[KEY_INTERFACE_LANGUAGE] = value.name }
    }

    suspend fun setAnswerLanguage(value: AppLanguage) {
        store.edit { it[KEY_ANSWER_LANGUAGE] = value.name }
    }

    suspend fun setFont(value: AppFont) {
        store.edit { it[KEY_FONT] = value.name }
    }

    suspend fun setBodyTextSizeSp(value: Int) {
        require(value in DisplaySettings.bodyTextSizeRange)
        store.edit { it[KEY_BODY_TEXT_SIZE] = value }
    }

    suspend fun setUiScalePercent(value: Int) {
        require(value in DisplaySettings.uiScaleRange)
        store.edit { it[KEY_UI_SCALE] = value }
    }

    suspend fun setListMarkers(value: ListMarkerSettings) {
        require(value == value.normalized())
        store.edit {
            it[KEY_LIST_MARKER_STYLE] = value.style.name
            it[KEY_LIST_MARKER_SIZE] = value.sizePercent
            it[KEY_LIST_MARKER_STROKE] = value.strokePercent
            it[KEY_LIST_MARKER_INDENT] = value.indentPercent
        }
    }

    suspend fun setDefaultSolveMode(value: SolveMode) {
        store.edit { it[KEY_SOLVE_MODE] = value.name }
    }

    suspend fun setWebSearchEnabled(value: Boolean) {
        store.edit { it[KEY_WEB_SEARCH] = value }
    }

    suspend fun setNickname(value: String) {
        store.edit { it[KEY_NICKNAME] = value.trim().take(MAX_NICKNAME_CHARS) }
    }

    suspend fun setAnswerFirst(value: Boolean) {
        store.edit { it[KEY_ANSWER_FIRST] = value }
    }

    suspend fun setKeepScreenOnInConversation(value: Boolean) {
        store.edit { it[KEY_KEEP_SCREEN_ON] = value }
    }

    suspend fun setAutoResumeOnNetworkLoss(value: Boolean) {
        store.edit { it[KEY_AUTO_RESUME_NETWORK] = value }
    }

    suspend fun setQuestionPhotoPreprocessing(value: Boolean) {
        store.edit { it[KEY_QUESTION_PHOTO_PREPROCESSING] = value }
    }

    suspend fun setHistoryAutoCleanupEnabled(value: Boolean) {
        store.edit { it[KEY_HISTORY_AUTO_CLEANUP] = value }
    }

    suspend fun setHistoryRetentionDays(value: Int) {
        require(value in 1..UserSettings.MAX_HISTORY_RETENTION_DAYS) { "保留期限为 1–365 天" }
        store.edit { it[KEY_HISTORY_RETENTION_DAYS] = value }
    }

    private companion object {
        val KEY_INTERFACE_LANGUAGE = stringPreferencesKey("interface_language")
        val KEY_ANSWER_LANGUAGE = stringPreferencesKey("answer_language")
        val KEY_FONT = stringPreferencesKey("font")
        val KEY_BODY_TEXT_SIZE = intPreferencesKey("body_text_size_sp")
        val KEY_UI_SCALE = intPreferencesKey("ui_scale_percent")
        val KEY_LIST_MARKER_STYLE = stringPreferencesKey("list_marker_style")
        val KEY_LIST_MARKER_SIZE = intPreferencesKey("list_marker_size_percent")
        val KEY_LIST_MARKER_STROKE = intPreferencesKey("list_marker_stroke_percent")
        val KEY_LIST_MARKER_INDENT = intPreferencesKey("list_marker_indent_percent")
        const val MAX_NICKNAME_CHARS = 16
        val KEY_EXPORT_PAPER = stringPreferencesKey("export_paper")
        val KEY_EXPORT_NIGHT = booleanPreferencesKey("export_night")
        val KEY_APPEARANCE = stringPreferencesKey("appearance")
        val KEY_THEME_STYLE = stringPreferencesKey("theme_style")
        val KEY_THEME_CONTRAST = stringPreferencesKey("theme_contrast")
        val KEY_SOLVE_MODE = stringPreferencesKey("default_solve_mode")
        val KEY_WEB_SEARCH = booleanPreferencesKey("web_search_enabled")
        val KEY_NICKNAME = stringPreferencesKey("nickname")
        val KEY_ANSWER_FIRST = booleanPreferencesKey("answer_first")
        val KEY_KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on_in_conversation")
        val KEY_AUTO_RESUME_NETWORK = booleanPreferencesKey("auto_resume_on_network_loss")
        val KEY_QUESTION_PHOTO_PREPROCESSING = booleanPreferencesKey("question_photo_preprocessing")
        val KEY_HISTORY_AUTO_CLEANUP = booleanPreferencesKey("history_auto_cleanup")
        val KEY_HISTORY_RETENTION_DAYS = intPreferencesKey("history_retention_days")
    }
}
