package io.github.endymuhardin.elrsfleet

import org.json.JSONException
import org.json.JSONObject

class DeviceReadException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** A 3.x device that cannot be updated without risking its settings. */
class OldFirmwareException(val productName: String, val version: String, val target: String, val reason: String) :
    Exception("$productName runs $version ($target): $reason")

enum class ModuleType { RX, TX }

/** What one ELRS device reports about itself. [options] and [config] are kept exactly as received. */
data class DeviceReport(
    val productName: String,
    val luaName: String,
    val version: String,
    val target: String,
    val moduleType: ModuleType,
    /** Null when the radio does not have that band. At least one is set. */
    val lowBandDomain: String?,
    val highBandDomain: String?,
    val uid: List<Int>,
    val uidType: String,
    val customHardware: Boolean,
    val pwmOutputs: Int,
    val options: JSONObject,
    val config: JSONObject,
) {
    val regulatoryDomain: String = listOfNotNull(lowBandDomain, highBandDomain).joinToString(" / ")
}

/** [target] is only served by firmware older than 4.0, which has no settings in /config. */
class RawResponses(val config: String, val hardware: String, val target: String? = null)

object DeviceReportParser {
    private const val SETTINGS = "/config settings"
    private const val TARGET = "/target"
    /** 3.x adds the commit to the version, such as "3.5.3 (40555e)". */
    private val BUILD_SUFFIX = Regex(""" \([0-9a-f]{6}\)$""")
    private val OLDEST_READABLE = ElrsVersion(3, 3, 0)

    /** 4.0 moved the product and version from /target to /config. */
    fun needsTarget(config: String): Boolean = !parseObject(config, "/config").has("settings")

    fun parse(raw: RawResponses): DeviceReport {
        val root = parseObject(raw.config, "/config")
        // 4.0 introduced the settings section.
        if (!root.has("settings")) {
            val old = parseObject(raw.target ?: throw DeviceReadException("Missing 'settings' in /config"), TARGET)
            return parseVersion3(root, old, parseObject(raw.hardware, "/hardware.json"))
        }
        val settings = requireObject(root, "settings")
        val config = requireObject(root, "config")
        val lowBand = if (requireBoolean(settings, "has_low_band")) requireString(settings, "reg_domain_low") else null
        val highBand = if (requireBoolean(settings, "has_high_band")) requireString(settings, "reg_domain_high") else null
        if (lowBand == null && highBand == null) throw DeviceReadException("Device reports no radio band")
        return DeviceReport(
            productName = requireString(settings, "product_name"),
            luaName = requireString(settings, "lua_name"),
            version = requireString(settings, "version"),
            target = requireString(settings, "target"),
            moduleType = moduleType(requireString(settings, "module-type")),
            lowBandDomain = lowBand,
            highBandDomain = highBand,
            uid = uid(config),
            uidType = requireString(settings, "uidtype"),
            customHardware = requireBoolean(settings, "custom_hardware"),
            pwmOutputs = if (config.has("pwm")) config.getJSONArray("pwm").length() else 0,
            options = requireObject(root, "options"),
            config = config,
        )
    }

    /** Reads 3.3.0 to 3.6.x, and translates it to what 4.x reports. */
    private fun parseVersion3(root: JSONObject, target: JSONObject, hardware: JSONObject): DeviceReport {
        val productName = requireString(target, "product_name", TARGET)
        val version = requireString(target, "version", TARGET).replace(BUILD_SUFFIX, "")
        val targetName = requireString(target, "target", TARGET)
        fun refuse(reason: String): Nothing = throw OldFirmwareException(productName, version, targetName, reason)

        val stable = ElrsVersion.parseStable(version) ?: refuse("$version is not a stable release.")
        if (stable < OLDEST_READABLE) {
            refuse("Versions before $OLDEST_READABLE do not report the active binding, so it could be lost.")
        }
        if ("LR1121" in targetName) refuse("Dual-band devices on 3.x do not report both of their regions.")

        val type = moduleType(targetName.substringAfterLast('_'))
        val config = requireObject(root, "config")
        val domain = requireString(target, "reg_domain", TARGET)
        val highBand = domain == "ISM2G4" || domain == "CE_LBT"
        val uidType = requireString(config, "uidtype", "/config config")
        return DeviceReport(
            productName = productName,
            luaName = requireString(target, "lua_name", TARGET),
            version = version,
            target = targetName,
            moduleType = type,
            lowBandDomain = if (highBand) null else domain,
            highBandDomain = if (highBand) domain else null,
            uid = uid(config),
            uidType = if (type == ModuleType.RX) receiverUidType(uidType) else uidType,
            // Only present in a layout edited on the device.
            customHardware = hardware.has("customised") && hardware.getBoolean("customised"),
            pwmOutputs = if (config.has("pwm")) config.getJSONArray("pwm").length() else 0,
            options = requireObject(root, "options"),
            config = config,
        )
    }

    /** 3.3 names the source of a binding; later versions only say whether there is one. */
    private fun receiverUidType(name: String): String = when (name) {
        "Flashed", "Overridden", "Traditional" -> "Bound"
        "Not set" -> "Not Bound"
        else -> name
    }

    private fun moduleType(name: String): ModuleType = when (name) {
        "RX" -> ModuleType.RX
        "TX" -> ModuleType.TX
        else -> throw DeviceReadException("Unknown module type '$name'")
    }

    private fun uid(config: JSONObject): List<Int> {
        val array = config.optJSONArray("uid") ?: throw DeviceReadException("Missing 'uid' in /config config")
        if (array.length() != 6) throw DeviceReadException("UID has ${array.length()} bytes, expected 6")
        return List(6) { array.getInt(it) }
    }

    private fun parseObject(body: String, source: String): JSONObject =
        try {
            JSONObject(body)
        } catch (e: JSONException) {
            throw DeviceReadException("$source did not return a JSON object", e)
        }

    private fun requireObject(root: JSONObject, key: String): JSONObject =
        root.optJSONObject(key) ?: throw DeviceReadException("Missing '$key' in /config")

    private fun requireString(settings: JSONObject, key: String, source: String = SETTINGS): String {
        val value = settings.opt(key) as? String
        if (value.isNullOrBlank()) throw DeviceReadException("Missing '$key' in $source")
        return value
    }

    private fun requireBoolean(settings: JSONObject, key: String): Boolean =
        settings.opt(key) as? Boolean ?: throw DeviceReadException("Missing '$key' in $SETTINGS")
}
