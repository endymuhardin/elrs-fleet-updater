package io.github.endymuhardin.elrsfleet

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Reads the official release list over the phone's normal internet connection. Blocking. */
object ReleaseClient {
    private const val INDEX_URL = "https://artifactory.expresslrs.org/ExpressLRS/index.json"
    private const val TIMEOUT_MS = 15_000

    fun fetch(): List<ElrsRelease> {
        val connection = URL(INDEX_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        val body = try {
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                throw ReleaseIndexException("The ELRS release server returned HTTP $status")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: IOException) {
            throw ReleaseIndexException("Could not load the ELRS release list: ${e.message}", e)
        } finally {
            connection.disconnect()
        }
        return ReleaseIndex.parse(body)
    }
}
