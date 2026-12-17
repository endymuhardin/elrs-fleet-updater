package io.github.endymuhardin.elrsfleet

import org.json.JSONArray
import org.json.JSONObject

sealed interface CheckResult {
    data object Completed : CheckResult
    class SettingsDiffer(val differences: List<String>) : CheckResult
    /** The device that answered does not run the image that was sent. */
    class NotUpdated(val productName: String, val version: String) : CheckResult
}

/** Compares what a device reports before and after an update. */
object UpdateCheck {
    private const val DISCRIMINATOR = "flash-discriminator"
    private val SECRET = setOf("uid", "wifi-ssid", "wifi-password")

    fun compare(before: DeviceReport, after: DeviceReport, version: ElrsVersion, discriminator: Int): CheckResult {
        // The discriminator is unique to the image, so it identifies both the device and the update.
        val sameImage = after.options.optLong(DISCRIMINATOR) == discriminator.toLong()
        if (!sameImage || after.version != version.toString() || after.productName != before.productName) {
            return CheckResult.NotUpdated(after.productName, after.version)
        }
        val differences = options(before, after) + binding(before, after) + config(before, after)
        return if (differences.isEmpty()) CheckResult.Completed else CheckResult.SettingsDiffer(differences)
    }

    private fun options(before: DeviceReport, after: DeviceReport): List<String> {
        val ignored = mutableSetOf(DISCRIMINATOR, "customised", "uart-inverted")
        // The active receiver binding is compared separately.
        if (before.moduleType == ModuleType.RX) ignored += "uid"
        return (keys(before.options) - ignored).mapNotNull { difference(it, before.options.get(it), after.options.opt(it)) }
    }

    private fun binding(before: DeviceReport, after: DeviceReport): List<String> {
        if (before.moduleType == ModuleType.RX && before.uidType != after.uidType) {
            return listOf("binding: ${before.uidType}, now ${after.uidType}")
        }
        if (before.uidType == "Not Bound") return emptyList()
        return if (before.uid == after.uid) emptyList() else listOf("binding UID changed")
    }

    /** Simple values present in both versions, plus the PWM outputs. */
    private fun config(before: DeviceReport, after: DeviceReport): List<String> {
        val simple = keys(before.config).filter { after.config.has(it) && isSimple(before.config.get(it)) }
            .mapNotNull { difference(it, before.config.get(it), after.config.get(it)) }
        return simple + pwm(before.version, before.config.optJSONArray("pwm"), after.config.optJSONArray("pwm"))
    }

    private fun pwm(version: String, before: JSONArray?, after: JSONArray?): List<String> {
        if (before == null) return emptyList()
        if (after == null || after.length() != before.length()) return listOf("number of PWM outputs changed")
        return (0 until before.length()).filter { i ->
            val old = before.getJSONObject(i)
            val new = after.getJSONObject(i)
            old.getInt("pin") != new.getInt("pin") || currentPwm(version, old.getLong("config")) != new.getLong("config")
        }.map { "PWM output ${it + 1} changed" }
    }

    /** The value 4.x stores for a PWM output set in [version], following RxConfig::Load in config.cpp. */
    fun currentPwm(version: String, raw: Long): Long {
        val release = checkNotNull(ElrsVersion.parseStable(version)) { "Not a stable release: $version" }
        if (release.major >= 4) return raw
        fun bits(position: Int, count: Int) = (raw shr position) and ((1L shl count) - 1)
        val hasDShot = release >= ElrsVersion(3, 4, 0)
        // DShot was added after mode 7 in 3.4, and DShot 3D after mode 8 in 4.0.
        var mode = bits(15, 4)
        if (!hasDShot && mode > 7) mode++
        if (mode > 8) mode++
        val failsafeMode = if (hasDShot) bits(20, 2) else 0
        // Failsafe now counts from 476 instead of 988.
        return (bits(0, 10) + 512) or (bits(10, 4) shl 11) or (bits(14, 1) shl 15) or (mode shl 16) or
            (bits(19, 1) shl 21) or (failsafeMode shl 22)
    }

    private fun difference(key: String, before: Any, after: Any?): String? = when {
        before.toString() == after?.toString() -> null
        key in SECRET -> "$key changed"
        after == null -> "$key: $before, now missing"
        else -> "$key: $before, now $after"
    }

    private fun isSimple(value: Any) = value !is JSONObject && value !is JSONArray

    private fun keys(json: JSONObject): List<String> = json.keys().asSequence().toList().sorted()
}
