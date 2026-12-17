package io.github.endymuhardin.elrsfleet

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CancellationException
import java.util.zip.ZipFile

class DownloadException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Downloads the official files into [directory]. Firmware is kept; hardware layouts are always fetched again. Blocking. */
class ReleaseStore(private val directory: File) {

    /** [progress] gets a percentage and returns false to cancel. */
    fun open(release: ElrsRelease, progress: (Int) -> Boolean): ReleaseFiles {
        if (!directory.isDirectory && !directory.mkdirs()) throw DownloadException("Cannot create $directory")
        val hardware = File(directory, "hardware.zip")
        download("$BASE_URL/hardware.zip", hardware) { true }
        val firmware = File(directory, "firmware-${release.hash}.zip")
        if (!firmware.exists()) download("$BASE_URL/${release.hash}/firmware.zip", firmware, progress)
        return ReleaseFiles(firmware, hardware)
    }

    private fun download(url: String, destination: File, progress: (Int) -> Boolean) {
        val partial = File(directory, destination.name + ".part")
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        try {
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) throw DownloadException("The ELRS server returned HTTP $status for $url")
            val expected = connection.contentLengthLong
            if (expected <= 0) throw DownloadException("The ELRS server did not report a file size for $url")
            copy(connection, partial, expected, progress)
            if (partial.length() != expected) throw DownloadException("Download incomplete: ${partial.length()} of $expected bytes")
            ZipFile(partial).close()
            if (!partial.renameTo(destination)) throw DownloadException("Cannot save ${destination.name}")
        } catch (e: IOException) {
            throw DownloadException("Download failed: ${e.message}", e)
        } finally {
            connection.disconnect()
            partial.delete()
        }
    }

    private fun copy(connection: HttpURLConnection, partial: File, expected: Long, progress: (Int) -> Boolean) {
        connection.inputStream.use { input ->
            partial.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    total += count
                    if (!progress((total * 100 / expected).toInt())) throw CancellationException("Download cancelled")
                }
            }
        }
    }

    private companion object {
        const val BASE_URL = "https://artifactory.expresslrs.org/ExpressLRS"
        const val TIMEOUT_MS = 20_000
    }
}
