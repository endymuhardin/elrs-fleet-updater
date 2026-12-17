package io.github.endymuhardin.elrsfleet

import java.io.File
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/** Summarises the image of every case in cases.json, to compare with the Web Flasher. Writes app.json. */
object ImageSummary {
    fun run(directory: File) {
        val cases = JSONArray(File(directory, "cases.json").readText())
        val output = JSONObject()
        val open = mutableMapOf<String, ReleaseFiles>()
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val files = open.getOrPut(case.getString("version")) {
                ReleaseFiles(File(directory, case.getString("firmwareZip")), File(directory, case.getString("hardwareZip")))
            }
            output.put(case.getString("id"), summary(files, case))
        }
        open.values.forEach { it.close() }
        File(directory, "app.json").writeText(output.toString())
    }

    private fun summary(files: ReleaseFiles, case: JSONObject): JSONObject = try {
        val report = DeviceReportParser.parse(RawResponses(case.getJSONObject("config").toString(), "{}"))
        val version = checkNotNull(ElrsVersion.parseStable(case.getString("version")))
        val image = files.buildImage(report, version, case.getInt("discriminator"))
        val options = image.size - case.getInt("logoSize") - 2048 - 512
        fun text(at: Int, size: Int) = String(image, at, size, Charsets.UTF_8).trimEnd('\u0000')
        val result = JSONObject()
            .put("size", image.size)
            .put("options", JSONObject(text(options, 512)))
            .put("layout", JSONObject(text(options + 512, 2048)))
        image.fill(0, options, options + 512 + 2048)
        val hash = MessageDigest.getInstance("SHA-256").digest(image)
        result.put("rest", hash.joinToString("") { "%02x".format(it) })
    } catch (e: Exception) {
        JSONObject().put("error", "${e.javaClass.simpleName}: ${e.message}")
    }
}
