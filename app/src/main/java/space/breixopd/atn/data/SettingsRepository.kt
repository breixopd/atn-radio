package space.breixopd.atn.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.atnDataStore by preferencesDataStore(name = "atn_settings")

enum class TtsEngine {
    DEVICE,
    AZURE,
}

data class AtnSettings(
    val openAiKey: String = "",
    val openAiModel: String = DEFAULT_OPENAI_MODEL,
    val azureKey: String = "",
    val azureRegion: String = "",
    val ttsEngine: TtsEngine = TtsEngine.DEVICE,
    val homeCity: String = "Washington, DC",
    val explicitLanguage: Boolean = true,
    val showMinutes: Int = 12,
    val liveNews: Boolean = true,
    val liveWeather: Boolean = true,
    val useDeviceArea: Boolean = false,
    val deviceArea: LocalArea? = null,
    val liveSports: Boolean = true,
    val autoGenerate: Boolean = false,
) {
    val hasOpenAiKey: Boolean get() = openAiKey.isNotBlank()
    val hasAzure: Boolean get() = azureKey.isNotBlank() && azureRegion.isNotBlank()

    companion object {
        const val DEFAULT_OPENAI_MODEL = "gpt-5.4-mini"
        val SHOW_LENGTHS = listOf(4, 8, 12, 20, 30)
    }
}

class SettingsRepository(private val context: Context) {

    private val secretBox = SecretBox()

    val settings: Flow<AtnSettings> = context.atnDataStore.data.map { prefs ->
        AtnSettings(
            openAiKey = secretBox.decrypt(prefs[Keys.OPENAI_KEY].orEmpty()),
            openAiModel = prefs[Keys.OPENAI_MODEL] ?: AtnSettings.DEFAULT_OPENAI_MODEL,
            azureKey = secretBox.decrypt(prefs[Keys.AZURE_KEY].orEmpty()),
            azureRegion = prefs[Keys.AZURE_REGION].orEmpty(),
            ttsEngine = prefs[Keys.TTS_ENGINE]
                ?.let { runCatching { TtsEngine.valueOf(it) }.getOrNull() }
                ?: TtsEngine.DEVICE,
            homeCity = prefs[Keys.HOME_CITY] ?: "Washington, DC",
            explicitLanguage = prefs[Keys.EXPLICIT] ?: true,
            showMinutes = prefs[Keys.SHOW_MINUTES] ?: 12,
            liveNews = prefs[Keys.LIVE_NEWS] ?: true,
            liveWeather = prefs[Keys.LIVE_WEATHER] ?: true,
            useDeviceArea = prefs[Keys.USE_DEVICE_AREA] ?: false,
            deviceArea = prefs[Keys.DEVICE_AREA]
                ?.let { runCatching { Json.decodeFromString<LocalArea>(it) }.getOrNull() },
            liveSports = prefs[Keys.LIVE_SPORTS] ?: true,
            autoGenerate = prefs[Keys.AUTO_GENERATE] ?: false,
        )
    }

    suspend fun snapshot(): AtnSettings = settings.first()

    suspend fun saveOpenAi(key: String, model: String) {
        context.atnDataStore.edit { prefs ->
            prefs[Keys.OPENAI_KEY] = secretBox.encrypt(key.trim())
            prefs[Keys.OPENAI_MODEL] = model.trim().ifBlank { AtnSettings.DEFAULT_OPENAI_MODEL }
        }
    }

    suspend fun saveAzure(key: String, region: String) {
        context.atnDataStore.edit { prefs ->
            prefs[Keys.AZURE_KEY] = secretBox.encrypt(key.trim())
            prefs[Keys.AZURE_REGION] = region.trim().lowercase()
        }
    }

    suspend fun setTtsEngine(engine: TtsEngine) {
        context.atnDataStore.edit { it[Keys.TTS_ENGINE] = engine.name }
    }

    suspend fun setHomeCity(city: String) {
        context.atnDataStore.edit { it[Keys.HOME_CITY] = city.trim() }
    }

    suspend fun setExplicit(enabled: Boolean) {
        context.atnDataStore.edit { it[Keys.EXPLICIT] = enabled }
    }

    suspend fun setShowMinutes(minutes: Int) {
        context.atnDataStore.edit { it[Keys.SHOW_MINUTES] = minutes }
    }

    suspend fun setLiveNews(enabled: Boolean) {
        context.atnDataStore.edit { it[Keys.LIVE_NEWS] = enabled }
    }

    suspend fun setLiveWeather(enabled: Boolean) {
        context.atnDataStore.edit { it[Keys.LIVE_WEATHER] = enabled }
    }

    suspend fun setUseDeviceArea(enabled: Boolean) {
        context.atnDataStore.edit {
            it[Keys.USE_DEVICE_AREA] = enabled
            if (!enabled) it.remove(Keys.DEVICE_AREA)
        }
    }

    suspend fun saveDeviceArea(area: LocalArea) {
        context.atnDataStore.edit {
            if (it[Keys.USE_DEVICE_AREA] == true) it[Keys.DEVICE_AREA] = Json.encodeToString(LocalArea.serializer(), area)
        }
    }

    suspend fun setLiveSports(enabled: Boolean) {
        context.atnDataStore.edit { it[Keys.LIVE_SPORTS] = enabled }
    }

    suspend fun setAutoGenerate(enabled: Boolean) {
        context.atnDataStore.edit { it[Keys.AUTO_GENERATE] = enabled }
    }

    private object Keys {
        val OPENAI_KEY = stringPreferencesKey("openai_key")
        val OPENAI_MODEL = stringPreferencesKey("openai_model")
        val AZURE_KEY = stringPreferencesKey("azure_key")
        val AZURE_REGION = stringPreferencesKey("azure_region")
        val TTS_ENGINE = stringPreferencesKey("tts_engine")
        val HOME_CITY = stringPreferencesKey("home_city")
        val EXPLICIT = booleanPreferencesKey("explicit_language")
        val SHOW_MINUTES = intPreferencesKey("show_minutes")
        val LIVE_NEWS = booleanPreferencesKey("live_news")
        val LIVE_WEATHER = booleanPreferencesKey("live_weather")
        val USE_DEVICE_AREA = booleanPreferencesKey("use_device_area")
        val DEVICE_AREA = stringPreferencesKey("device_area")
        val LIVE_SPORTS = booleanPreferencesKey("live_sports")
        val AUTO_GENERATE = booleanPreferencesKey("auto_generate")
    }
}

/**
 * Encrypts API keys with a non-exportable AES/GCM key held by the Android Keystore.
 * Ciphertext is stored as Base64(iv || ciphertext).
 */
class SecretBox {

    fun encrypt(plain: String): String {
        if (plain.isBlank()) return ""
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val payload = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            return Base64.encodeToString(payload, Base64.NO_WRAP)
        } catch (error: Exception) {
            throw IOException("Could not encrypt the key with Android Keystore.", error)
        }
    }

    fun decrypt(encoded: String): String {
        if (encoded.isBlank()) return ""
        return runCatching {
            val payload = Base64.decode(encoded, Base64.NO_WRAP)
            if (payload.size < 13) return ""
            val iv = payload.copyOfRange(0, 12)
            val body = payload.copyOfRange(12, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(body), Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "atn_api_secrets"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
