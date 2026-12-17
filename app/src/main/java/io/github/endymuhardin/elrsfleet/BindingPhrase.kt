package io.github.endymuhardin.elrsfleet

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/** Turns a binding phrase into the 6-byte UID, like the Web Flasher and the ELRS build scripts. */
object BindingPhrase {

    fun uid(phrase: String): List<Int> {
        require(phrase.isNotEmpty()) { "The binding phrase is empty" }
        val digest = MessageDigest.getInstance("MD5").digest("-DMY_BINDING_PHRASE=\"$phrase\"".toByteArray(Charsets.UTF_8))
        return digest.take(6).map { it.toInt() and 0xFF }
    }

    /** Phone keyboards often add a space, which would give a different binding. */
    fun hasOuterSpace(phrase: String): Boolean = phrase != phrase.trim()
}

fun DeviceReport.isBoundTo(newUid: List<Int>): Boolean = when (moduleType) {
    ModuleType.RX -> uidType == "Bound" && uid == newUid
    ModuleType.TX -> options.has("uid") && uid == newUid
}

/** What the device should report once it uses [newUid], with everything else unchanged. */
fun DeviceReport.withBinding(newUid: List<Int>): DeviceReport {
    // Loaned and volatile receivers do not use the UID in the image.
    if (moduleType == ModuleType.RX && uidType != "Bound" && uidType != "Not Bound") {
        throw NotSupportedException("This receiver's binding is '$uidType', which cannot be replaced. Update it manually.")
    }
    return copy(
        uid = newUid,
        uidType = if (moduleType == ModuleType.RX) "Bound" else "Flashed",
        options = JSONObject(options.toString()).put("uid", JSONArray(newUid)),
    )
}
