package io.github.endymuhardin.elrsfleet

import android.net.Network
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import org.json.JSONException
import org.json.JSONObject

/** The upload did not complete, so the device keeps its current firmware. */
class UploadException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** HTTP client for a device. Blocking. */
class ElrsClient(private val baseUrl: String, private val connect: (URL) -> URLConnection) {

    /** A device on its own access point. */
    constructor(network: Network) : this("http://10.0.0.1", network::openConnection)

    fun read(): RawResponses {
        val config = get("/config")
        val target = if (DeviceReportParser.needsTarget(config)) get("/target") else null
        return RawResponses(config = config, hardware = get("/hardware.json"), target = target)
    }

    private fun get(path: String): String {
        val connection = open(path)
        connection.readTimeout = READ_TIMEOUT_MS
        try {
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) throw DeviceReadException("GET $path returned HTTP $status")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: IOException) {
            throw DeviceReadException("GET $path failed: ${e.message}", e)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Sends the file and lets the device run its own target check.
     * Returns true if the device confirmed it, false if everything was sent but no answer came back.
     */
    fun upload(file: UploadFile, progress: (Int) -> Unit): Boolean {
        val head = "--$BOUNDARY\r\nContent-Disposition: form-data; name=\"upload\"; filename=\"${file.name}\"\r\n" +
            "Content-Type: application/octet-stream\r\n\r\n"
        val body = head.toByteArray() + file.bytes + "\r\n--$BOUNDARY--\r\n".toByteArray()
        val connection = open("/update")
        connection.readTimeout = UPLOAD_TIMEOUT_MS
        connection.requestMethod = "POST"
        connection.doOutput = true
        // Also stops HttpURLConnection from silently sending the file twice.
        connection.setFixedLengthStreamingMode(body.size)
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$BOUNDARY")
        connection.setRequestProperty("X-FileSize", file.bytes.size.toString())
        try {
            send(connection, body, progress)
            val reply = try {
                val status = connection.responseCode
                if (status != HttpURLConnection.HTTP_OK) throw UploadException("The device refused the file: HTTP $status")
                connection.inputStream.bufferedReader().use { it.readText() }
            } catch (e: IOException) {
                return false
            }
            checkReply(reply)
            return true
        } finally {
            connection.disconnect()
        }
    }

    private fun send(connection: HttpURLConnection, body: ByteArray, progress: (Int) -> Unit) {
        var sent = 0
        try {
            connection.outputStream.use { output ->
                while (sent < body.size) {
                    val count = minOf(CHUNK, body.size - sent)
                    output.write(body, sent, count)
                    sent += count
                    progress((sent.toLong() * 100 / body.size).toInt())
                }
            }
        } catch (e: IOException) {
            // Once everything is written, the device may have accepted it and restarted.
            if (sent < body.size) throw UploadException("Sending stopped at ${sent.toLong() * 100 / body.size}%: ${e.message}", e)
        }
    }

    private fun checkReply(reply: String) {
        val json = try {
            JSONObject(reply)
        } catch (e: JSONException) {
            throw UploadException("The device sent an unexpected answer: $reply", e)
        }
        when (val status = json.optString("status")) {
            "ok" -> Unit
            "mismatch" -> throw UploadException("The device refused the file because it is for another target.")
            else -> throw UploadException("The device reported '$status': ${json.optString("msg")}")
        }
    }

    private fun open(path: String): HttpURLConnection {
        val connection = connect(URL(baseUrl + path)) as HttpURLConnection
        connection.connectTimeout = READ_TIMEOUT_MS
        connection.useCaches = false
        return connection
    }

    private companion object {
        const val READ_TIMEOUT_MS = 10_000
        const val UPLOAD_TIMEOUT_MS = 60_000
        const val CHUNK = 4096
        const val BOUNDARY = "elrs-fleet-7d1c0f5a93e24b68"
    }
}
