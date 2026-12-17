package io.github.endymuhardin.elrsfleet

import java.io.ByteArrayOutputStream
import org.json.JSONArray
import org.json.JSONObject

class ImageException(message: String) : Exception(message)

/** Options to write into the image, taken from what the device reports. */
object ImageOptions {
    private const val UID = "uid"
    private const val DISCRIMINATOR = "flash-discriminator"

    /**
     * A new [discriminator] makes the device use these options instead of its saved /options.json.
     * "customised" only marks options edited after flashing, so it does not belong in an image.
     */
    fun from(report: DeviceReport, discriminator: Int): JSONObject {
        require(discriminator > 0) { "The flash discriminator must be positive" }
        val options = JSONObject(report.options.toString())
        if (options.has(DISCRIMINATOR) && options.getLong(DISCRIMINATOR) == discriminator.toLong()) {
            throw ImageException("The new flash discriminator equals the current one")
        }
        options.remove("customised")
        // Reported by older 3.x transmitters, not used by 4.x.
        options.remove("uart-inverted")
        if (report.moduleType == ModuleType.RX) {
            options.remove(UID)
            receiverUid(report)?.let { options.put(UID, JSONArray(it)) }
        }
        return options.put(DISCRIMINATOR, discriminator)
    }

    /** A receiver may have been rebound since it was flashed, so its active UID counts, not the flashed one. */
    private fun receiverUid(report: DeviceReport): List<Int>? = when (report.uidType) {
        "Bound" -> report.uid
        "Not Bound" -> null
        else -> throw NotSupportedException(
            "This receiver's binding is '${report.uidType}', which cannot be kept. Update it manually.",
        )
    }
}

/**
 * Builds the file for POST /update, the same way as the ExpressLRS Web Flasher (configure.js).
 * After the firmware: product name, Lua name, options, hardware layout, then a logo if the product has one.
 */
object FirmwareImage {
    const val PRODUCT_NAME_SIZE = 128
    const val LUA_NAME_SIZE = 16
    const val OPTIONS_SIZE = 512
    const val LAYOUT_SIZE = 2048

    private const val IMAGE_MAGIC = 0xE9
    private val TARGET_MAGIC = byteArrayOf(0xBE.toByte(), 0xEF.toByte(), 0xCA.toByte(), 0xFE.toByte())

    fun build(
        target: HardwareTarget,
        firmware: ByteArray,
        layout: JSONObject,
        logo: ByteArray?,
        options: JSONObject,
    ): ByteArray {
        if ((target.logoFile != null) != (logo != null)) throw ImageException("Logo does not match the target")
        val end = firmwareEnd(firmware, target.platform)
        checkTarget(firmware, end, target.firmware.uppercase())

        val merged = JSONObject(layout.toString())
        target.overlay?.let { overlay -> overlay.keys().forEach { merged.put(it, overlay.get(it)) } }

        val image = ByteArrayOutputStream(end + PRODUCT_NAME_SIZE + LUA_NAME_SIZE + OPTIONS_SIZE + LAYOUT_SIZE)
        image.write(firmware, 0, end)
        image.writeField("product name", target.productName, PRODUCT_NAME_SIZE)
        image.writeField("Lua name", target.luaName, LUA_NAME_SIZE)
        image.writeField("options", options.toString(), OPTIONS_SIZE)
        image.writeField("hardware layout", merged.toString(), LAYOUT_SIZE)
        if (logo != null) image.write(logo, 0, logo.size)
        return image.toByteArray()
    }

    /** Where the ESP image ends, which is where the device looks for the appended data. */
    fun firmwareEnd(binary: ByteArray, platform: String): Int {
        val esp32 = when (platform) {
            "esp32", "esp32-c3", "esp32-s3" -> true
            "esp8285" -> false
            else -> throw NotSupportedException("The $platform platform cannot be updated with this app.")
        }
        val header = if (esp32) 0 else 0x1000
        if (byteAt(binary, header) != IMAGE_MAGIC) throw ImageException("Not an ESP firmware file")
        var position = if (esp32) 24L else 0x1008L
        repeat(byteAt(binary, header + 1)) {
            if (position + 8 > binary.size) throw ImageException("The firmware file is incomplete")
            val at = position.toInt()
            var size = 0L
            for (i in 3 downTo 0) size = (size shl 8) or byteAt(binary, at + 4 + i).toLong()
            position += 8 + size
        }
        position = (position + 16) and 15L.inv()
        if (esp32) position += 32
        if (position > binary.size) throw ImageException("The firmware file is incomplete")
        return position.toInt()
    }

    /** The device compares this marker on upload, but skips that for compressed files. */
    private fun checkTarget(firmware: ByteArray, end: Int, name: String) {
        val marker = TARGET_MAGIC + name.toByteArray(Charsets.US_ASCII) + 0
        val found = (0..end - marker.size).any { start -> marker.indices.all { firmware[start + it] == marker[it] } }
        if (!found) throw ImageException("The firmware file is not built for $name")
    }

    private fun ByteArrayOutputStream.writeField(name: String, value: String, size: Int) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        if (bytes.size > size) throw ImageException("The $name needs ${bytes.size} bytes, only $size fit")
        write(bytes, 0, bytes.size)
        repeat(size - bytes.size) { write(0) }
    }

    private fun byteAt(binary: ByteArray, position: Int): Int {
        if (position >= binary.size) throw ImageException("The firmware file is incomplete")
        return binary[position].toInt() and 0xFF
    }
}
