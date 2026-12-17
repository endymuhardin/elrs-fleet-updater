package io.github.endymuhardin.elrsfleet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ElrsVersionTest {

    @Test
    fun `lists stable 4_x releases newest first and never 3_x`() {
        val body = """{"branches":{"master":"x"},"tags":{"3.6.4":"a","4.0.0":"b","4.10.0":"c","4.9.0":"d",
            "4.11.0-RC1":"e","3.3.0":"f"}}"""
        val releases = ReleaseIndex.parse(body)
        assertEquals(listOf("4.10.0", "4.9.0", "4.0.0"), releases.map { it.version.toString() })
        assertEquals("c", releases.first().hash)
    }

    @Test
    fun `rejects an unusable release list`() {
        assertThrows(ReleaseIndexException::class.java) { ReleaseIndex.parse("<html>") }
        assertThrows(ReleaseIndexException::class.java) { ReleaseIndex.parse("""{"tags":{"3.6.4":"a"}}""") }
    }

    @Test
    fun `compares device version with the selected one`() {
        val selected = ElrsVersion(4, 0, 1)
        assertEquals(VersionChange.SAME, versionChange("4.0.1", selected))
        assertEquals(VersionChange.UPGRADE, versionChange("3.6.4", selected))
        assertEquals(VersionChange.DOWNGRADE, versionChange("4.1.0", selected))
        assertEquals(VersionChange.UNKNOWN, versionChange("4.1.0-RC1", selected))
    }
}
