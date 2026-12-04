package com.saudiplate.alpr.data.repo

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Passwords live outside Room, encrypted by an Android Keystore master key. */
@Singleton
class CredentialStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences? = try {
        val key = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "camera_credentials",
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (_: Throwable) {
        null
    }

    fun savePassword(sourceId: Long, password: String) {
        prefs?.edit()?.putString(key(sourceId), password)?.apply()
    }

    fun password(sourceId: Long): String? = prefs?.getString(key(sourceId), null)

    fun deletePassword(sourceId: Long) {
        prefs?.edit()?.remove(key(sourceId))?.apply()
    }

    private fun key(id: Long) = "camera_${id}_password"
}
