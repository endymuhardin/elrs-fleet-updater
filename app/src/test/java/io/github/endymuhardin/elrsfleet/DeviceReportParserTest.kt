package io.github.endymuhardin.elrsfleet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Payloads follow the fields written by devWIFI.cpp in ELRS 4.0.0 and 4.1.0. */
class DeviceReportParserTest {

    private val hardware = """{"serial_rx":3,"serial_tx":1}"""
    private val receiver = """{"options":{"uid":[1,2,3,4,5,6],"wifi-on-interval":60,"wifi-ssid":"myhome",
        "wifi-password":"secret","rcvr-uart-baud":115200,"lock-on-first-connection":true,"domain":0},
        "config":{"uid":[9,8,7,6,5,4],"modelid":255,"pwm":[{"config":1,"pin":0},{"config":2,"pin":1}]},
        "settings":{"product_name":"RadioMaster ER6","lua_name":"RM ER6","uidtype":"Bound","ssid":"myhome",
        "target":"UNIFIED_ESP32_2400_RX","version":"4.0.1","module-type":"RX","custom_hardware":false,
        "has_low_band":false,"has_high_band":true,"reg_domain_high":"ISM2G4"}}"""
    private val transmitter = """{"options":{"tlm-interval":240,"unlock-higher-power":true},
        "config":{"uid":[1,2,3,4,5,6]},
        "settings":{"product_name":"RadioMaster Nomad","lua_name":"RM Nomad","uidtype":"Flashed",
        "target":"UNIFIED_ESP32_LR1121_TX","version":"4.1.0","module-type":"TX","custom_hardware":true,
        "has_low_band":true,"has_high_band":true,"reg_domain_low":"FCC915","reg_domain_high":"ISM2G4"}}"""

    private fun parse(config: String) = DeviceReportParser.parse(RawResponses(config, hardware))

    @Test
    fun `reads a receiver and uses the active UID`() {
        val report = parse(receiver)
        assertEquals("RadioMaster ER6", report.productName)
        assertEquals("4.0.1", report.version)
        assertEquals(ModuleType.RX, report.moduleType)
        assertEquals("ISM2G4", report.regulatoryDomain)
        assertEquals(listOf(9, 8, 7, 6, 5, 4), report.uid)
        assertEquals(2, report.pwmOutputs)
        assertEquals(115200, report.options.getInt("rcvr-uart-baud"))
        assertFalse(report.customHardware)
    }

    @Test
    fun `reads a dual band transmitter with a custom layout`() {
        val report = parse(transmitter)
        assertEquals(ModuleType.TX, report.moduleType)
        assertEquals("FCC915 / ISM2G4", report.regulatoryDomain)
        assertTrue(report.customHardware)
    }

    private fun version3(
        version: String = "3.3.0",
        uidType: String = "Traditional",
        target: String = "UNIFIED_ESP8285_2400_RX",
        hardware: String = "{}",
    ): DeviceReport {
        val config = """{"options":{"rcvr-uart-baud":420000,"domain":0},"config":{"uid":[9,8,7,6,5,4],"uidtype":"$uidType",
            "pwm":[{"config":512,"pin":0}],"product_name":"Generic PWM"}}"""
        assertTrue(DeviceReportParser.needsTarget(config))
        val body = """{"target":"$target","version":"$version","product_name":"Generic PWM","lua_name":"PWM","reg_domain":"CE_LBT"}"""
        return DeviceReportParser.parse(RawResponses(config, hardware, body))
    }

    @Test
    fun `reads a 3_x receiver like a 4_x one`() {
        assertFalse(DeviceReportParser.needsTarget(receiver))
        val report = version3()
        assertEquals("Generic PWM", report.productName)
        assertEquals(ModuleType.RX, report.moduleType)
        assertEquals("CE_LBT", report.highBandDomain)
        assertEquals(null, report.lowBandDomain)
        assertEquals(listOf(9, 8, 7, 6, 5, 4), report.uid)
        assertEquals("Bound", report.uidType)
        assertEquals(1, report.pwmOutputs)
        assertFalse(report.customHardware)
        assertEquals("3.5.3", version3(version = "3.5.3 (40555e)").version)
        assertEquals("Not Bound", version3(uidType = "Not set").uidType)
        assertEquals("On loan", version3(uidType = "On loan").uidType)
        assertTrue(version3(hardware = """{"customised":true}""").customHardware)
    }

    @Test
    fun `refuses 3_x devices that do not report enough`() {
        val old = assertThrows(OldFirmwareException::class.java) { version3(version = "3.2.1") }
        assertEquals("Generic PWM", old.productName)
        assertEquals("3.2.1", old.version)
        assertThrows(OldFirmwareException::class.java) { version3(version = "3.6.0-RC1 (40555e)") }
        assertThrows(OldFirmwareException::class.java) { version3(version = "master (40555e)") }
        assertThrows(OldFirmwareException::class.java) { version3(target = "UNIFIED_ESP32_LR1121_RX") }
    }

    @Test
    fun `fails when a required value is missing`() {
        val error = assertThrows(DeviceReadException::class.java) {
            parse(receiver.replace("\"custom_hardware\":false,", ""))
        }
        assertEquals("Missing 'custom_hardware' in /config settings", error.message)
    }

    @Test
    fun `fails when the device returns something other than JSON`() {
        assertThrows(DeviceReadException::class.java) { parse("<html></html>") }
    }

    @Test
    fun `shared report hides password, network name and UID`() {
        val raw = RawResponses(receiver, hardware)
        val text = ReportText.shareable(DeviceReportParser.parse(raw), raw)
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("myhome"))
        assertFalse(Regex("""9,\s*8,\s*7""").containsMatchIn(text))
        assertFalse(Regex("""1,\s*2,\s*3""").containsMatchIn(text))
        assertTrue(text.contains("115200"))
    }

    @Test
    fun `on-screen options hide the password`() {
        val options = ReportText.options(parse(receiver)).toMap()
        assertEquals("(hidden)", options["wifi-password"])
        assertEquals("115200", options["rcvr-uart-baud"])
    }
}
