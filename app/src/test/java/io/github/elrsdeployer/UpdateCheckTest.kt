package io.github.elrsdeployer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {

    private fun receiver(
        version: String = "4.1.0",
        discriminator: Int = 8,
        uid: String = "[9,8,7,6,5,4]",
        baud: Int = 115200,
        pwm: Int = 1,
        uidType: String = "Bound",
        extra: String = "",
    ) = DeviceReportParser.parse(
        RawResponses(
            """{"options":{"uid":[1,1,1,1,1,1],"rcvr-uart-baud":$baud,"wifi-password":"secret"$extra,"flash-discriminator":$discriminator},
            "config":{"uid":$uid,"serial-protocol":0,"pwm":[{"config":$pwm,"pin":0,"features":${version.length}}]},
            "settings":{"product_name":"Acme RX","lua_name":"Acme","uidtype":"$uidType","target":"T","version":"$version",
            "module-type":"RX","custom_hardware":false,"has_low_band":false,"has_high_band":true,"reg_domain_high":"ISM2G4"}}""",
            "{}",
        ),
    )

    private val before = receiver(version = "4.0.0", discriminator = 7)

    private fun compare(after: DeviceReport) = UpdateCheck.compare(before, after, ElrsVersion(4, 1, 0), 8)

    @Test
    fun `unchanged settings complete the update, new options are fine`() {
        assertEquals(CheckResult.Completed, compare(receiver(extra = ""","new-option":1""")))
    }

    @Test
    fun `lists changed settings without secrets`() {
        val result = compare(receiver(uid = "[1,2,3,4,5,6]", baud = 420000, pwm = 2)) as CheckResult.SettingsDiffer
        assertEquals(
            listOf("rcvr-uart-baud: 115200, now 420000", "binding UID changed", "PWM output 1 changed"),
            result.differences,
        )
    }

    @Test
    fun `lost binding is reported`() {
        val result = compare(receiver(uidType = "Not Bound")) as CheckResult.SettingsDiffer
        assertEquals(listOf("binding: Bound, now Not Bound"), result.differences)
    }

    @Test
    fun `old version or another device is not an update`() {
        assertTrue(compare(receiver(version = "4.0.0", discriminator = 7)) is CheckResult.NotUpdated)
        // Another device of the same model that already runs the new version.
        assertTrue(compare(receiver(discriminator = 99)) is CheckResult.NotUpdated)
    }

    @Test
    fun `going back is only allowed from versions with a known settings format`() {
        checkDowngrade("4.1.0")
        assertThrows(NotSupportedException::class.java) { checkDowngrade("4.2.0") }
    }
}
