package io.github.endymuhardin.elrsfleet

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BindingPhraseTest {

    private val newUid = listOf(65, 245, 33, 230, 58, 226)

    private fun report(type: ModuleType, uidType: String, uidOption: String = "\"uid\":[1,1,1,1,1,1],", discriminator: Int = 7) =
        DeviceReport(
            "Acme", "Acme", "4.1.0", "T", type, null, "ISM2G4", listOf(1, 1, 1, 1, 1, 1), uidType, false, 0,
            JSONObject("""{$uidOption"wifi-ssid":"home","flash-discriminator":$discriminator}"""), JSONObject(),
        )

    /** Expected values come from the Web Flasher's phrase.js. */
    @Test
    fun `gives the same UID as the Web Flasher`() {
        mapOf(
            "expresslrs" to newUid,
            "My Phrase 123" to listOf(228, 46, 13, 172, 157, 171),
            "a\"b\\c" to listOf(204, 114, 224, 82, 104, 156),
            "kué-日本" to listOf(20, 172, 3, 188, 223, 26),
            "x".repeat(60) to listOf(204, 209, 110, 115, 219, 9),
        ).forEach { (phrase, uid) -> assertEquals(phrase, uid, BindingPhrase.uid(phrase)) }
    }

    @Test
    fun `notices outer spaces only`() {
        assertTrue(BindingPhrase.hasOuterSpace("phrase "))
        assertTrue(BindingPhrase.hasOuterSpace(" "))
        assertFalse(BindingPhrase.hasOuterSpace("my phrase"))
        assertFalse(BindingPhrase.hasOuterSpace(""))
    }

    @Test
    fun `image carries the new binding and the other settings`() {
        listOf(
            report(ModuleType.RX, "Bound"),
            report(ModuleType.RX, "Not Bound", uidOption = ""),
            report(ModuleType.TX, "Flashed"),
            report(ModuleType.TX, "Overridden"),
            report(ModuleType.TX, "Not set (using MAC address)", uidOption = ""),
        ).forEach { before ->
            assertFalse(before.isBoundTo(newUid))
            val expected = before.withBinding(newUid)
            assertTrue(expected.isBoundTo(newUid))
            val options = ImageOptions.from(expected, 8)
            assertEquals("[65,245,33,230,58,226]", options.getJSONArray("uid").toString())
            assertEquals("home", options.getString("wifi-ssid"))
        }
    }

    @Test
    fun `check expects the new binding`() {
        listOf(ModuleType.RX to "Bound", ModuleType.TX to "Flashed").forEach { (type, uidType) ->
            val expected = report(type, uidType).withBinding(newUid)
            val version = ElrsVersion(4, 1, 0)
            val changed = report(type, uidType, "\"uid\":[65,245,33,230,58,226],", 8).copy(uid = newUid)
            assertEquals(CheckResult.Completed, UpdateCheck.compare(expected, changed, version, 8))
            val unchanged = report(type, uidType, discriminator = 8)
            assertTrue(UpdateCheck.compare(expected, unchanged, version, 8) is CheckResult.SettingsDiffer)
        }
    }

    @Test
    fun `temporary receiver bindings are refused`() {
        listOf("Loaned", "Volatile", "On loan").forEach { type ->
            assertThrows(NotSupportedException::class.java) { report(ModuleType.RX, type).withBinding(newUid) }
        }
    }
}
