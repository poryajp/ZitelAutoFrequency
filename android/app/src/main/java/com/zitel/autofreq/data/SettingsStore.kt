package com.zitel.autofreq.data

import android.content.Context

/** Persistence contract for [ModemSettings]. */
interface ModemSettingsStore {
    fun load(): ModemSettings
    fun save(settings: ModemSettings)
}

/** [ModemSettingsStore] backed by private app SharedPreferences. */
class SharedPrefsSettingsStore(context: Context) : ModemSettingsStore {

    private val prefs = context.applicationContext
        .getSharedPreferences("zitel_autofreq_prefs", Context.MODE_PRIVATE)

    override fun load(): ModemSettings {
        val address = prefs.getString(KEY_ADDRESS, null)?.trim()?.takeIf { it.isNotEmpty() }
            ?: ZitelClient.DEFAULT_ADDRESS
        val username = prefs.getString(KEY_USERNAME, null)?.trim()?.takeIf { it.isNotEmpty() }
            ?: ZitelClient.DEFAULT_USERNAME
        val password = prefs.getString(KEY_PASSWORD, null)?.takeIf { it.isNotEmpty() }
            ?: ZitelClient.DEFAULT_PASSWORD
        val frequencies = prefs.getString(KEY_FREQUENCIES, null)
            ?.let(ModemSettings::parseFrequencies)
            ?: DEFAULT_FREQUENCIES
        return ModemSettings(address, username, password, frequencies)
    }

    override fun save(settings: ModemSettings) {
        prefs.edit()
            .putString(KEY_ADDRESS, settings.address.trim())
            .putString(KEY_USERNAME, settings.username.trim())
            .putString(KEY_PASSWORD, settings.password)
            .putString(KEY_FREQUENCIES, settings.frequencies.joinToString(","))
            .apply()
    }

    private companion object {
        const val KEY_ADDRESS = "modem_address"
        const val KEY_USERNAME = "modem_username"
        const val KEY_PASSWORD = "modem_password"
        const val KEY_FREQUENCIES = "candidate_frequencies"
    }
}
