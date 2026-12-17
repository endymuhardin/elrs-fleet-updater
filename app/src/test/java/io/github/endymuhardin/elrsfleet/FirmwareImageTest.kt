package io.github.endymuhardin.elrsfleet

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class FirmwareImageTest {

    private val targets = """{"acme":{"name":"Acme","rx_2400":{"one":{"product_name":"Acme RX","lua_name":"Acme",
        "layout_file":"A.json","overlay":{"led":5},"min_version":"4.0.1","platform":"esp32",
        "firmware":"Unified_ESP32_2400_RX"}}}}"""
    private val options = """{"uid":[1,1,1,1,1,1],"wifi-ssid":"home","rcvr-uart-baud":115200,"customised":true,"flash-discriminator":7}"""

    private fun report(
        type: ModuleType = ModuleType.RX,
        uidType: String = "Bound",
        target: String = "UNIFIED_ESP32_2400_RX",
        custom: Boolean = false,
        name: String = "Acme RX",
    ) = DeviceReport(name, "Acme", "4.0.1", target, type, null, "ISM2G4", listOf(9, 8, 7, 6, 5, 4), uidType, custom, 0, JSONObject(options), JSONObject())

    private fun find(report: DeviceReport, version: ElrsVersion = ElrsVersion(4, 1, 0)) =
        HardwareCatalog(targets).find(report, version)

    /** One segment holding the target marker, then bytes that are not part of the image. */
    private fun firmware(name: String = "UNIFIED_ESP32_2400_RX"): ByteArray {
        val body = byteArrayOf(-66, -17, -54, -2) + name.toByteArray() + ByteArray(64 - 4 - name.length)
        return byteArrayOf(0xE9.toByte(), 1) + ByteArray(22) + ByteArray(4) + byteArrayOf(64, 0, 0, 0) + body + ByteArray(200) { 1 }
    }

    @Test
    fun `receiver options carry the active binding and every other setting`() {
        val result = ImageOptions.from(report(), 8)
        assertEquals("[9,8,7,6,5,4]", result.getJSONArray("uid").toString())
        assertEquals("home", result.getString("wifi-ssid"))
        assertEquals(115200, result.getInt("rcvr-uart-baud"))
        assertEquals(8, result.getInt("flash-discriminator"))
        assertFalse(result.has("customised"))
    }

    @Test
    fun `unbound receiver gets no binding`() {
        assertFalse(ImageOptions.from(report(uidType = "Not Bound"), 8).has("uid"))
    }

    @Test
    fun `temporary receiver binding is refused`() {
        listOf("Loaned", "Volatile").forEach { type ->
            assertThrows(NotSupportedException::class.java) { ImageOptions.from(report(uidType = type), 8) }
        }
    }

    @Test
    fun `transmitter keeps its flashed binding, or none`() {
        val flashed = report(ModuleType.TX, "Flashed")
        assertEquals("[1,1,1,1,1,1]", ImageOptions.from(flashed, 8).getJSONArray("uid").toString())
        flashed.options.remove("uid")
        assertFalse(ImageOptions.from(flashed, 8).has("uid"))
    }

    @Test
    fun `reusing the discriminator is refused`() {
        assertThrows(ImageException::class.java) { ImageOptions.from(report(), 7) }
    }

    @Test
    fun `devices that do not match an official target are refused`() {
        assertThrows(NotSupportedException::class.java) { find(report(custom = true)) }
        assertThrows(NotSupportedException::class.java) { find(report(name = "Unified RX")) }
        assertThrows(NotSupportedException::class.java) { find(report(target = "UNIFIED_ESP8285_2400_RX")) }
        assertThrows(NotSupportedException::class.java) { find(report(type = ModuleType.TX)) }
        assertThrows(NotSupportedException::class.java) { find(report(), ElrsVersion(4, 0, 0)) }
    }

    @Test
    fun `image has each field at its place`() {
        val image = FirmwareImage.build(find(report()), firmware(), JSONObject("""{"led":1,"cs":2}"""), null, JSONObject("""{"a":1}"""))
        val end = 144 // 24 header + 8 segment header + 64 data, aligned to 112, then 32 for the hash
        assertEquals(end + 128 + 16 + 512 + 2048, image.size)
        assertArrayEquals(firmware().copyOf(end), image.copyOf(end))
        fun text(at: Int, size: Int) = String(image, at, size).trimEnd('\u0000')
        assertEquals("Acme RX", text(end, 128))
        assertEquals("Acme", text(end + 128, 16))
        assertEquals("""{"a":1}""", text(end + 144, 512))
        val layout = JSONObject(text(end + 656, 2048))
        assertEquals(5, layout.getInt("led"))
        assertEquals(2, layout.getInt("cs"))
    }

    @Test
    fun `wrong or damaged firmware is refused`() {
        fun build(binary: ByteArray, options: String = "{}") =
            FirmwareImage.build(find(report()), binary, JSONObject(), null, JSONObject(options))
        assertThrows(ImageException::class.java) { build(firmware("UNIFIED_ESP32_2400_TX")) }
        assertThrows(ImageException::class.java) { build(firmware().copyOf(90)) }
        assertThrows(ImageException::class.java) { build(ByteArray(300)) }
        assertThrows(ImageException::class.java) { build(firmware(), """{"a":"${"x".repeat(512)}"}""") }
    }
}
