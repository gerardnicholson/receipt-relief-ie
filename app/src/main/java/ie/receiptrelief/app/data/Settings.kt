package ie.receiptrelief.app.data

import android.content.Context
import ie.receiptrelief.core.TaxProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Small, non-sensitive preferences (tax rate, couple status, work-from-home days, app lock). */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _profile = MutableStateFlow(load())
    val profile: StateFlow<TaxProfile> = _profile

    var appLockEnabled: Boolean
        get() = prefs.getBoolean("app_lock", true)
        set(v) { prefs.edit().putBoolean("app_lock", v).apply() }

    var lastReminderEpochDay: Long
        get() = prefs.getLong("last_reminder", 0)
        set(v) { prefs.edit().putLong("last_reminder", v).apply() }

    private fun load(): TaxProfile {
        val days = prefs.all.filterKeys { it.startsWith("wfh_") }
            .mapNotNull { (k, v) -> k.removePrefix("wfh_").toIntOrNull()?.let { it to (v as? Int ?: 0) } }
            .toMap()
        return TaxProfile(
            marginalRatePercent = prefs.getInt("rate", 40),
            jointlyAssessed = prefs.getBoolean("joint", false),
            remoteDaysByYear = days,
            tuitionFullTime = prefs.getBoolean("tuition_ft", true),
        )
    }

    fun update(profile: TaxProfile) {
        prefs.edit().apply {
            putInt("rate", profile.marginalRatePercent)
            putBoolean("joint", profile.jointlyAssessed)
            putBoolean("tuition_ft", profile.tuitionFullTime)
            profile.remoteDaysByYear.forEach { (y, d) -> putInt("wfh_$y", d) }
        }.apply()
        _profile.value = profile
    }
}
