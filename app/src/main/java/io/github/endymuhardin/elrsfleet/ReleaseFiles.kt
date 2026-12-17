package io.github.endymuhardin.elrsfleet

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipFile
import org.json.JSONObject

/** A file ready for POST /update. */
class UploadFile(val name: String, val bytes: ByteArray)

/** The downloaded official files: firmware.zip of one release, and the shared hardware.zip. */
class ReleaseFiles(firmwareZip: File, hardwareZip: File) : Closeable {
    private val firmware = ZipFile(firmwareZip)
    private val hardware = ZipFile(hardwareZip)

    val catalog = HardwareCatalog(read(hardware, "targets.json").toString(Charsets.UTF_8))

    /** ESP8285 devices take a gzip file, because the image does not fit next to the running firmware. */
    fun buildUpload(report: DeviceReport, version: ElrsVersion, discriminator: Int): UploadFile {
        val image = buildImage(report, version, discriminator)
        if (catalog.find(report, version).platform != "esp8285") return UploadFile("firmware.bin", image)
        val compressed = ByteArrayOutputStream()
        GZIPOutputStream(compressed).use { it.write(image) }
        return UploadFile("firmware.bin.gz", compressed.toByteArray())
    }

    fun buildImage(report: DeviceReport, version: ElrsVersion, discriminator: Int): ByteArray {
        val target = catalog.find(report, version)
        val layout = read(hardware, "${target.moduleType}/${target.layoutFile}").toString(Charsets.UTF_8)
        return FirmwareImage.build(
            target = target,
            firmware = read(firmware, "firmware/${buildFolder(report)}/${target.firmware}/firmware.bin"),
            layout = JSONObject(layout),
            logo = target.logoFile?.let { read(hardware, "logo/$it") },
            options = ImageOptions.from(report, discriminator),
        )
    }

    /** 2.4 GHz rules are fixed at build time. Sub-GHz rules are the "domain" option, the same in both folders. */
    private fun buildFolder(report: DeviceReport): String = when (report.highBandDomain) {
        "CE_LBT" -> "LBT"
        "ISM2G4", null -> "FCC"
        else -> throw NotSupportedException("Unknown 2.4 GHz region '${report.highBandDomain}'. Update it manually.")
    }

    private fun read(zip: ZipFile, path: String): ByteArray {
        val entry = zip.getEntry(path) ?: throw CatalogException("'$path' is missing from the official files")
        return zip.getInputStream(entry).use { it.readBytes() }
    }

    override fun close() {
        firmware.close()
        hardware.close()
    }
}
