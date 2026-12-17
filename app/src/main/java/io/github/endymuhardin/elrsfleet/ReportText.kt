package io.github.endymuhardin.elrsfleet

import org.json.JSONObject

object ReportText {
    private const val HIDDEN = "(hidden)"

    /** Every option for display, sorted by name, without the Wi-Fi password. */
    fun options(report: DeviceReport): List<Pair<String, String>> =
        report.options.keys().asSequence().toList().sorted().map { key ->
            key to if (key == "wifi-password") HIDDEN else report.options.get(key).toString()
        }

    /** Summary plus raw responses, without the Wi-Fi password or binding UID. */
    fun shareable(report: DeviceReport, raw: RawResponses): String = buildString {
        appendLine(report.productName)
        appendLine("${report.version}, ${report.target}, ${report.regulatoryDomain}, ${report.uidType}")
        appendLine()
        if (raw.target != null) {
            appendLine("/target")
            appendLine(raw.target)
            appendLine()
        }
        appendLine("/config")
        appendLine(redact(raw.config))
        appendLine()
        appendLine("/hardware.json")
        appendLine(raw.hardware)
    }

    private fun redact(configBody: String): String {
        val root = JSONObject(configBody)
        for (section in listOf("options", "config", "settings")) {
            val part = root.optJSONObject(section) ?: continue
            for (key in listOf("uid", "wifi-ssid", "wifi-password", "ssid")) {
                if (part.has(key)) part.put(key, HIDDEN)
            }
        }
        return root.toString(1)
    }
}
