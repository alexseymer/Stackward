package dev.stackward.check

import android.content.Context

/**
 * Per-host list of failed systemd units the operator chose to hide. Stored on the phone only;
 * the host still reports them on every check — the app filters them for display and severity.
 */
class IgnoredServicesRepository(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getIgnored(profileId: String): Set<String> =
        prefs.getStringSet(prefKey(profileId), emptySet())?.toSet() ?: emptySet()

    fun ignore(profileId: String, unit: String) {
        val next = getIgnored(profileId).toMutableSet()
        next.add(unit)
        prefs.edit().putStringSet(prefKey(profileId), next).apply()
    }

    fun unignore(profileId: String, unit: String) {
        val next = getIgnored(profileId).toMutableSet()
        if (next.remove(unit)) {
            prefs.edit().putStringSet(prefKey(profileId), next).apply()
        }
    }

    fun clearHost(profileId: String) {
        prefs.edit().remove(prefKey(profileId)).apply()
    }

    private fun prefKey(profileId: String) = "ignored_$profileId"

    companion object {
        private const val PREFS_NAME = "stackward_ignored_services"
    }
}