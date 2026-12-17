package io.github.endymuhardin.elrsfleet

import org.json.JSONException
import org.json.JSONObject

/** The device cannot be updated by this app. Nothing was changed on it. */
class NotSupportedException(message: String) : Exception(message)

class CatalogException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** One product from the official targets.json. */
class HardwareTarget(
    val moduleType: ModuleType,
    val productName: String,
    val luaName: String,
    val platform: String,
    val firmware: String,
    val layoutFile: String,
    val overlay: JSONObject?,
    val logoFile: String?,
    val minVersion: ElrsVersion,
    val maxVersion: ElrsVersion?,
)

class HardwareCatalog(targetsJson: String) {

    private val root = try {
        JSONObject(targetsJson)
    } catch (e: JSONException) {
        throw CatalogException("targets.json is not valid", e)
    }

    /** The only target this device can be, checked against the version to install. */
    fun find(report: DeviceReport, version: ElrsVersion): HardwareTarget {
        if (report.customHardware) {
            throw NotSupportedException("This device has a custom pin layout. Update it manually.")
        }
        val matches = entries(report.moduleType).filter { it.getString("product_name") == report.productName }
        if (matches.isEmpty()) {
            throw NotSupportedException("'${report.productName}' is not in the official device list. Update it manually.")
        }
        val entry = matches.singleOrNull { it.getString("firmware").uppercase() == report.target }
            ?: throw NotSupportedException(
                "'${report.productName}' runs ${report.target}, which is not its official firmware. Update it manually.",
            )
        val target = parse(report.moduleType, entry)
        if (version < target.minVersion) {
            throw NotSupportedException("${report.productName} needs ELRS ${target.minVersion} or newer.")
        }
        if (target.maxVersion != null && version > target.maxVersion) {
            throw NotSupportedException("${report.productName} supports ELRS up to ${target.maxVersion}.")
        }
        return target
    }

    /** Layout is vendor -> category such as "tx_2400" -> device. Vendors also hold plain values such as "name". */
    private fun entries(type: ModuleType): List<JSONObject> {
        val prefix = type.name.lowercase() + "_"
        return root.keys().asSequence().toList().mapNotNull { root.optJSONObject(it) }.flatMap { vendor ->
            vendor.keys().asSequence().toList().filter { it.startsWith(prefix) }.flatMap { category ->
                val devices = vendor.getJSONObject(category)
                devices.keys().asSequence().toList().map { devices.getJSONObject(it) }
            }
        }
    }

    private fun parse(type: ModuleType, entry: JSONObject): HardwareTarget = try {
        HardwareTarget(
            moduleType = type,
            productName = entry.getString("product_name"),
            luaName = entry.getString("lua_name"),
            platform = entry.getString("platform"),
            firmware = entry.getString("firmware"),
            layoutFile = entry.getString("layout_file"),
            overlay = if (entry.has("overlay")) entry.getJSONObject("overlay") else null,
            logoFile = if (entry.has("logo_file")) entry.getString("logo_file") else null,
            minVersion = version(entry.getString("min_version")),
            maxVersion = if (entry.has("max_version")) version(entry.getString("max_version")) else null,
        )
    } catch (e: JSONException) {
        throw CatalogException("targets.json entry is incomplete: ${e.message}", e)
    }

    private fun version(text: String): ElrsVersion =
        ElrsVersion.parseStable(text) ?: throw CatalogException("targets.json has an invalid version '$text'")
}
