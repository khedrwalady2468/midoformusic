package com.music.bitchord.adhan

import android.content.Context
import android.content.SharedPreferences
import com.music.bitchord.data.adhan.AdhanLocation
import com.music.bitchord.data.adhan.AdhanPrayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The phone's Adhan preferences, mirrored into [StateFlow]s so Settings can
 * draw them without polling SharedPreferences.
 *
 * Every setter persists first, then asks [AdhanScheduler] to re-arm the next
 * alarm — the one place that knows how to read these values back is the
 * scheduler, so no caller has to remember to do it.
 */
object AdhanSettings {
    private const val PREFS = "adhan"
    private const val KEY_ENABLED = "adhan_enabled"
    private const val KEY_AUDIO_URI = "adhan_file"
    private const val KEY_RESUME = "adhan_resume_after"
    private const val KEY_LOCATION = "adhan_location"
    private const val KEY_PRAYERS = "adhan_prayers"
    private const val KEY_LAST_FIRED = "adhan_last_fired"
    private const val NO_PRAYERS = "NONE"

    private var prefs: SharedPreferences? = null

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _audioUri = MutableStateFlow("")
    val audioUri: StateFlow<String> = _audioUri.asStateFlow()

    private val _resumeAfter = MutableStateFlow(true)
    val resumeAfter: StateFlow<Boolean> = _resumeAfter.asStateFlow()

    private val _location = MutableStateFlow(AdhanLocation.CAIRO)
    val location: StateFlow<AdhanLocation> = _location.asStateFlow()

    private val _prayers = MutableStateFlow(AdhanPrayer.entries.toSet())
    val prayers: StateFlow<Set<AdhanPrayer>> = _prayers.asStateFlow()

    private val _lastFiredKey = MutableStateFlow<String?>(null)

    /** Loads the stored values once; safe to call from every entry point. */
    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = store
        _enabled.value = store.getBoolean(KEY_ENABLED, false)
        _audioUri.value = store.getString(KEY_AUDIO_URI, "") ?: ""
        _resumeAfter.value = store.getBoolean(KEY_RESUME, true)
        _location.value = AdhanLocation.fromStored(
            store.getString(KEY_LOCATION, null) ?: AdhanLocation.CAIRO.name,
        )
        val storedPrayers = store.getString(KEY_PRAYERS, null)
        _prayers.value = when (storedPrayers) {
            null -> AdhanPrayer.entries.toSet()
            NO_PRAYERS -> emptySet()
            else -> AdhanPrayer.parseSet(storedPrayers)
        }
        _lastFiredKey.value = store.getString(KEY_LAST_FIRED, null)
    }

    fun setEnabled(context: Context, value: Boolean) {
        init(context)
        _enabled.value = value
        prefs?.edit()?.putBoolean(KEY_ENABLED, value)?.apply()
        AdhanScheduler.reschedule(context)
    }

    fun setAudioUri(context: Context, value: String) {
        init(context)
        _audioUri.value = value
        prefs?.edit()?.putString(KEY_AUDIO_URI, value)?.apply()
        AdhanScheduler.reschedule(context)
    }

    fun setResumeAfter(context: Context, value: Boolean) {
        init(context)
        _resumeAfter.value = value
        prefs?.edit()?.putBoolean(KEY_RESUME, value)?.apply()
    }

    fun setLocation(context: Context, value: AdhanLocation) {
        init(context)
        _location.value = value
        prefs?.edit()?.putString(KEY_LOCATION, value.name)?.apply()
        AdhanScheduler.reschedule(context)
    }

    fun setPrayers(context: Context, value: Set<AdhanPrayer>) {
        init(context)
        _prayers.value = value
        val stored = if (value.isEmpty()) NO_PRAYERS else value.joinToString(",") { it.name }
        prefs?.edit()?.putString(KEY_PRAYERS, stored)?.apply()
        AdhanScheduler.reschedule(context)
    }

    fun lastFiredKey(context: Context): String? {
        init(context)
        return _lastFiredKey.value
    }

    fun setLastFiredKey(context: Context, key: String) {
        init(context)
        _lastFiredKey.value = key
        prefs?.edit()?.putString(KEY_LAST_FIRED, key)?.apply()
    }
}
