package io.github.endymuhardin.elrsfleet

import java.io.File
import org.junit.Assume.assumeNotNull
import org.junit.Test

/** Skipped unless ELRS_COMPARE_DIR is set. It needs cases.json and the official zip files there. */
class WebFlasherComparisonTest {

    @Test
    fun `summarise an image for every official target`() {
        val directory = System.getenv("ELRS_COMPARE_DIR")
        assumeNotNull(directory)
        ImageSummary.run(File(directory))
    }
}
