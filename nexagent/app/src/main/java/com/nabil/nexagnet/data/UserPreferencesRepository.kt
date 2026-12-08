package com.nabil.nexagnet.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nabil.nexagnet.domain.AutoReplyMode
import com.nabil.nexagnet.domain.GeminiModelOption
import com.nabil.nexagnet.domain.ListeningMode
import com.nabil.nexagnet.domain.PreferredLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.nexAgentDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "nexagent_preferences"
)

data class NexAgentSettings(
    val setupCompleted: Boolean = false,
    val selectedModelId: String = GeminiModelOption.DEFAULT.modelId,
    val wakeWordPhrase: String = "Hey NexAgent",
    val wakeWordEnabled: Boolean = false,
    val wakeWordSensitivity: Float = 0.65f,
    val listeningMode: ListeningMode = ListeningMode.TAP_TO_TALK,
    val preferredLanguage: PreferredLanguage = PreferredLanguage.AUTO,
    val allowCloudScreenAnalysis: Boolean = false,
    val localOnlyMode: Boolean = false,
    val voiceFeedbackEnabled: Boolean = true,
    val requireConfirmationForSensitive: Boolean = false,
    val shizukuIntegrationEnabled: Boolean = false,
    val lastConnectionVerifiedAt: Long = 0L,
    /** After setup, launching the app starts the background agent + floating bubble and closes the UI. */
    val autoCloseOnLaunch: Boolean = true,
    val floatingBubbleEnabled: Boolean = true,
    val autoReplyMode: AutoReplyMode = AutoReplyMode.OFF,
    val autoReplyDisclose: Boolean = true,
    val followUpListening: Boolean = true,
    /** Always listening: no wake word needed, the conversation stays open until you say stop. */
    val handsFree: Boolean = true,
    /** Gemini voice used for every spoken reply (all are female voices). */
    val voiceName: String = "Sulafat",
    val assistantMode: com.nabil.nexagnet.domain.AssistantMode = com.nabil.nexagnet.domain.AssistantMode.NORMAL,
    val assistantName: String = "NexAgent",
    val ownerName: String = "",
    val brainPersona: String = ""
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val SETUP_COMPLETED = booleanPreferencesKey("setup_completed")
        val SELECTED_MODEL = stringPreferencesKey("selected_model_id")
        val WAKE_WORD_PHRASE = stringPreferencesKey("wake_word_phrase")
        val WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        val WAKE_WORD_SENSITIVITY = floatPreferencesKey("wake_word_sensitivity")
        val LISTENING_MODE = stringPreferencesKey("listening_mode")
        val PREFERRED_LANGUAGE = stringPreferencesKey("preferred_language")
        val ALLOW_CLOUD_SCREEN = booleanPreferencesKey("allow_cloud_screen_analysis")
        val LOCAL_ONLY_MODE = booleanPreferencesKey("local_only_mode")
        val VOICE_FEEDBACK = booleanPreferencesKey("voice_feedback_enabled")
        val REQUIRE_CONFIRMATION = booleanPreferencesKey("require_confirmation_sensitive")
        val SHIZUKU_ENABLED = booleanPreferencesKey("shizuku_enabled")
        val LAST_CONNECTION_VERIFIED_AT = stringPreferencesKey("last_connection_verified_at")
        val AUTO_CLOSE = booleanPreferencesKey("auto_close_on_launch")
        val BUBBLE = booleanPreferencesKey("floating_bubble_enabled")
        val AUTO_REPLY_MODE = stringPreferencesKey("auto_reply_mode")
        val AUTO_REPLY_DISCLOSE = booleanPreferencesKey("auto_reply_disclose")
        val FOLLOW_UP = booleanPreferencesKey("follow_up_listening")
        val HANDS_FREE = booleanPreferencesKey("hands_free_listening")
        val VOICE_NAME = stringPreferencesKey("voice_name")
        val ASSISTANT_MODE = stringPreferencesKey("assistant_mode")
        val ASSISTANT_NAME = stringPreferencesKey("assistant_name")
        val OWNER_NAME = stringPreferencesKey("owner_name")
        val BRAIN_PERSONA = stringPreferencesKey("brain_persona")
    }

    val settingsFlow: Flow<NexAgentSettings> = context.nexAgentDataStore.data.map { prefs ->
        NexAgentSettings(
            setupCompleted = prefs[Keys.SETUP_COMPLETED] ?: false,
            selectedModelId = GeminiModelOption.fromId(prefs[Keys.SELECTED_MODEL].orEmpty()).modelId,
            wakeWordPhrase = prefs[Keys.WAKE_WORD_PHRASE] ?: "Hey NexAgent",
            wakeWordEnabled = prefs[Keys.WAKE_WORD_ENABLED] ?: false,
            wakeWordSensitivity = prefs[Keys.WAKE_WORD_SENSITIVITY] ?: 0.65f,
            listeningMode = runCatching {
                ListeningMode.valueOf(prefs[Keys.LISTENING_MODE] ?: ListeningMode.TAP_TO_TALK.name)
            }.getOrDefault(ListeningMode.TAP_TO_TALK),
            preferredLanguage = runCatching {
                PreferredLanguage.valueOf(prefs[Keys.PREFERRED_LANGUAGE] ?: PreferredLanguage.AUTO.name)
            }.getOrDefault(PreferredLanguage.AUTO),
            allowCloudScreenAnalysis = prefs[Keys.ALLOW_CLOUD_SCREEN] ?: false,
            localOnlyMode = prefs[Keys.LOCAL_ONLY_MODE] ?: false,
            voiceFeedbackEnabled = prefs[Keys.VOICE_FEEDBACK] ?: true,
            requireConfirmationForSensitive = prefs[Keys.REQUIRE_CONFIRMATION] ?: false,
            shizukuIntegrationEnabled = prefs[Keys.SHIZUKU_ENABLED] ?: false,
            lastConnectionVerifiedAt = prefs[Keys.LAST_CONNECTION_VERIFIED_AT]?.toLongOrNull() ?: 0L,
            autoCloseOnLaunch = prefs[Keys.AUTO_CLOSE] ?: true,
            floatingBubbleEnabled = prefs[Keys.BUBBLE] ?: true,
            autoReplyMode = runCatching {
                AutoReplyMode.valueOf(prefs[Keys.AUTO_REPLY_MODE] ?: AutoReplyMode.OFF.name)
            }.getOrDefault(AutoReplyMode.OFF),
            autoReplyDisclose = prefs[Keys.AUTO_REPLY_DISCLOSE] ?: true,
            followUpListening = prefs[Keys.FOLLOW_UP] ?: true,
            handsFree = prefs[Keys.HANDS_FREE] ?: true,
            voiceName = prefs[Keys.VOICE_NAME] ?: "Sulafat",
            assistantMode = runCatching { com.nabil.nexagnet.domain.AssistantMode.valueOf(prefs[Keys.ASSISTANT_MODE] ?: "NORMAL") }
                .getOrDefault(com.nabil.nexagnet.domain.AssistantMode.NORMAL),
            assistantName = prefs[Keys.ASSISTANT_NAME] ?: "NexAgent",
            ownerName = prefs[Keys.OWNER_NAME] ?: "",
            brainPersona = prefs[Keys.BRAIN_PERSONA] ?: ""
        )
    }

    suspend fun setSetupCompleted(completed: Boolean) {
        context.nexAgentDataStore.edit { it[Keys.SETUP_COMPLETED] = completed }
    }

    suspend fun setSelectedModel(modelId: String) {
        context.nexAgentDataStore.edit { it[Keys.SELECTED_MODEL] = modelId }
    }

    suspend fun setWakeWordConfig(phrase: String, enabled: Boolean, sensitivity: Float) {
        context.nexAgentDataStore.edit {
            it[Keys.WAKE_WORD_PHRASE] = phrase.trim().ifEmpty { "Hey NexAgent" }
            it[Keys.WAKE_WORD_ENABLED] = enabled
            it[Keys.WAKE_WORD_SENSITIVITY] = sensitivity.coerceIn(0.1f, 1.0f)
        }
    }

    suspend fun setListeningMode(mode: ListeningMode) {
        context.nexAgentDataStore.edit { it[Keys.LISTENING_MODE] = mode.name }
    }

    suspend fun setPreferredLanguage(language: PreferredLanguage) {
        context.nexAgentDataStore.edit { it[Keys.PREFERRED_LANGUAGE] = language.name }
    }

    suspend fun setAllowCloudScreenAnalysis(allowed: Boolean) {
        context.nexAgentDataStore.edit { it[Keys.ALLOW_CLOUD_SCREEN] = allowed }
    }

    suspend fun setLocalOnlyMode(localOnly: Boolean) {
        context.nexAgentDataStore.edit { it[Keys.LOCAL_ONLY_MODE] = localOnly }
    }

    suspend fun setVoiceFeedbackEnabled(enabled: Boolean) {
        context.nexAgentDataStore.edit { it[Keys.VOICE_FEEDBACK] = enabled }
    }

    suspend fun setAssistantMode(mode: com.nabil.nexagnet.domain.AssistantMode) {
        context.nexAgentDataStore.edit { it[Keys.ASSISTANT_MODE] = mode.name }
    }

    suspend fun setVoiceName(name: String) {
        context.nexAgentDataStore.edit { it[Keys.VOICE_NAME] = name }
    }

    suspend fun setHandsFree(enabled: Boolean) {
        context.nexAgentDataStore.edit { it[Keys.HANDS_FREE] = enabled }
    }

    suspend fun setRequireConfirmationForSensitive(required: Boolean) {
        context.nexAgentDataStore.edit { it[Keys.REQUIRE_CONFIRMATION] = required }
    }

    suspend fun setShizukuEnabled(enabled: Boolean) {
        context.nexAgentDataStore.edit { it[Keys.SHIZUKU_ENABLED] = enabled }
    }

    suspend fun setLastConnectionVerifiedAt(timestamp: Long) {
        context.nexAgentDataStore.edit { it[Keys.LAST_CONNECTION_VERIFIED_AT] = timestamp.toString() }
    }

    suspend fun setAutoCloseOnLaunch(v: Boolean) { context.nexAgentDataStore.edit { it[Keys.AUTO_CLOSE] = v } }
    suspend fun setFloatingBubbleEnabled(v: Boolean) { context.nexAgentDataStore.edit { it[Keys.BUBBLE] = v } }
    suspend fun setAutoReplyMode(m: AutoReplyMode) { context.nexAgentDataStore.edit { it[Keys.AUTO_REPLY_MODE] = m.name } }
    suspend fun setAutoReplyDisclose(v: Boolean) { context.nexAgentDataStore.edit { it[Keys.AUTO_REPLY_DISCLOSE] = v } }
    suspend fun setFollowUpListening(v: Boolean) { context.nexAgentDataStore.edit { it[Keys.FOLLOW_UP] = v } }
    suspend fun setBrainProfile(assistantName: String, ownerName: String, persona: String) {
        context.nexAgentDataStore.edit {
            it[Keys.ASSISTANT_NAME] = assistantName.trim().ifEmpty { "NexAgent" }
            it[Keys.OWNER_NAME] = ownerName.trim()
            it[Keys.BRAIN_PERSONA] = persona.trim().take(1500)
        }
    }
}
