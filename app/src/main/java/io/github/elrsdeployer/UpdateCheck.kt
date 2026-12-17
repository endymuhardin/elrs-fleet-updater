package io.github.elrsdeployer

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
        val ignored = mutableSetOf(DISCRIMINATOR, "customised")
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
        return simple + pwm(before.config.optJSONArray("pwm"), after.config.optJSONArray("pwm"))
    }

    private fun pwm(before: JSONArray?, after: JSONArray?): List<String> {
        if (before == null) return emptyList()
        if (after == null || after.length() != before.length()) return listOf("number of PWM outputs changed")
        return (0 until before.length()).filter { i ->
            listOf("config", "pin").any { before.getJSONObject(i).get(it).toString() != after.getJSONObject(i).opt(it)?.toString() }
        }.map { "PWM output ${it + 1} changed" }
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
