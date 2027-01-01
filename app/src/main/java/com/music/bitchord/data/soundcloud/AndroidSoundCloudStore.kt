package com.music.bitchord.data.soundcloud

import android.content.Context
import android.content.SharedPreferences

/**
 * [SoundCloudCredentialStore] backed by SharedPreferences, for the Android
 * build.
 *
 * The SoundCloud client id is a public web client id — it is embedded in the
 * SoundCloud front-end bundle, so it is not a secret — but it still belongs in
 * the app's private storage rather than being discovered on every launch.
 */
class AndroidSoundCloudCredentialStore(context: Context) : SoundCloudCredentialStore {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("soundcloud_meta", Context.MODE_PRIVATE)

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
}

/**
 * Points the engine's `store` at the SharedPreferences-backed one.
 *
 * Call once at startup, before anything asks the SoundCloud API for a
 * client id; the first call discovers and caches it.
 */
fun installSoundCloudStore(context: Context) {
    store = AndroidSoundCloudCredentialStore(context.applicationContext)
}
