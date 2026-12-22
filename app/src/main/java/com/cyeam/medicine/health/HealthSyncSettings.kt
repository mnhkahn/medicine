package com.cyeam.medicine.health

import android.content.Context

class HealthSyncSettings(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "health_sync",
        Context.MODE_PRIVATE
    )

    fun isEnabled(provider: String): Boolean = preferences.getBoolean(provider, false)

    fun setEnabled(provider: String, enabled: Boolean) {
        preferences.edit().putBoolean(provider, enabled).apply()
    }
}
