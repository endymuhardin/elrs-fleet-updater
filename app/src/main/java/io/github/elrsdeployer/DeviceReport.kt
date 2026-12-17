package io.github.elrsdeployer

import org.json.JSONException
import org.json.JSONObject

class DeviceReadException(message: String, cause: Throwable? = null) : Exception(message, cause)

enum class ModuleType { RX, TX }

/** What one ELRS 4.x device reports about itself. [options] and [config] are kept exactly as received. */
class DeviceReport(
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

class RawResponses(val config: String, val hardware: String)

object DeviceReportParser {
    private const val SETTINGS = "/config settings"

    fun parse(raw: RawResponses): DeviceReport {
        val root = parseObject(raw.config, "/config")
        // 4.0 introduced the settings section.
        if (!root.has("settings")) {
            throw DeviceReadException("This device runs ELRS 3.x or older. Update it to 4.x manually first.")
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

    private fun requireString(settings: JSONObject, key: String): String {
        val value = settings.opt(key) as? String
        if (value.isNullOrBlank()) throw DeviceReadException("Missing '$key' in $SETTINGS")
        return value
    }

    private fun requireBoolean(settings: JSONObject, key: String): Boolean =
        settings.opt(key) as? Boolean ?: throw DeviceReadException("Missing '$key' in $SETTINGS")
}
