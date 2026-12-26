package com.fiik.EditFlows.update

import android.content.Context

/** Guarda qual versão do app já teve as novidades exibidas. */
object UpdateSeenStore {
    const val PREFS_NAME = "update_seen"
    const val KEY_LAST_SEEN_VERSION = "last_seen_version"
    const val KEY_DONT_DISTURB = "dont_disturb"

    fun lastSeenVersion(context: Context): String? {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_SEEN_VERSION, null)
    }

    fun markSeen(context: Context, versionName: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_SEEN_VERSION, versionName)
            .apply()
    }

    /** Quando true, a checagem automática não exibe ofertas nem novidades. */
    fun isDontDisturb(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DONT_DISTURB, false)
    }

    fun setDontDisturb(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DONT_DISTURB, enabled)
            .apply()
    }
}
