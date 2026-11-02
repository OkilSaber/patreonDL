package com.patreondl.app.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.dataStore by preferencesDataStore("session")

sealed interface SessionState {
    data object Loading : SessionState
    data class LoggedOut(val expired: Boolean = false) : SessionState
    data object LoggedIn : SessionState
}

/** Le cookie donne accès à tout le compte : il n'existe sur disque que chiffré par le Keystore. */
class SessionStore(private val context: Context) {
    private val cookieKey = stringPreferencesKey("cookie")
    private val folderKey = stringPreferencesKey("folder")

    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state

    private val _folder = MutableStateFlow<String?>(null)
    val folder: StateFlow<String?> = _folder

    @Volatile
    var cookie: String? = null
        private set

    suspend fun load() {
        val preferences: Preferences = context.dataStore.data.first()
        _folder.value = preferences[folderKey]
        cookie = preferences[cookieKey]?.let { runCatching { decrypt(it) }.getOrNull() }
        _state.value = if (cookie != null) SessionState.LoggedIn else SessionState.LoggedOut()
    }

    /** Rend le cookie utilisable pour un appel de validation, sans encore l'enregistrer. */
    fun useTemporarily(value: String?) {
        cookie = value
    }

    suspend fun save(value: String) {
        val encrypted = encrypt(value)
        context.dataStore.edit { it[cookieKey] = encrypted }
        cookie = value
        _state.value = SessionState.LoggedIn
    }

    suspend fun expire() = clear(expired = true)

    suspend fun clear(expired: Boolean = false) {
        context.dataStore.edit { it.remove(cookieKey) }
        cookie = null
        _state.value = SessionState.LoggedOut(expired)
    }

    suspend fun saveFolder(uri: String) {
        context.dataStore.edit { it[folderKey] = uri }
        _folder.value = uri
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val payload = cipher.iv + cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val payload = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, payload, 0, IV_BYTES))
        return String(cipher.doFinal(payload, IV_BYTES, payload.size - IV_BYTES))
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "patreondl_session"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
