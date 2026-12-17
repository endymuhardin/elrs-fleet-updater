package io.github.endymuhardin.elrsfleet

import java.io.DataInputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Uses a local server that answers like devWIFI.cpp. */
class ElrsClientTest {

    private val server = ServerSocket(0)
    private val client = ElrsClient("http://localhost:${server.localPort}", URL::openConnection)
    private val file = UploadFile("firmware.bin", ByteArray(1_600_000) { (it * 31).toByte() })
    private var requests = 0
    private var head = ""
    private var body = ByteArray(0)

    @After
    fun close() = server.close()

    /** Reads [limit] body bytes, or all of them, then sends [answer], or drops the connection if it is null. */
    private fun serve(answer: String?, limit: Int = Int.MAX_VALUE) = thread(isDaemon = true) {
        while (!server.isClosed) {
            val socket = runCatching { server.accept() }.getOrNull() ?: return@thread
            socket.use { handle(it, answer, limit) }
        }
    }

    private fun handle(socket: Socket, answer: String?, limit: Int) {
        requests++
        val input = DataInputStream(socket.getInputStream().buffered())
        head = buildString { while (!endsWith("\r\n\r\n")) append(input.readByte().toInt().toChar()) }
        val length = Regex("(?i)content-length: (\\d+)").find(head)!!.groupValues[1].toInt()
        body = ByteArray(minOf(length, limit)).also { input.readFully(it) }
        if (answer == null) {
            socket.setSoLinger(true, 0)
            return
        }
        socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${answer.length}\r\nConnection: close\r\n\r\n$answer".toByteArray())
    }

    @Test
    fun `sends the file once, unchanged, with its size`() {
        serve("""{"status": "ok", "msg": "Update complete."}""")
        val progress = mutableListOf<Int>()
        assertTrue(client.upload(file) { progress += it })
        assertEquals(1, requests)
        assertTrue(head.startsWith("POST /update HTTP/1.1"))
        assertTrue(head.contains("X-FileSize: 1600000"))
        val text = String(body, Charsets.ISO_8859_1)
        val start = text.indexOf("\r\n\r\n") + 4
        assertTrue(text.substring(0, start).contains("name=\"upload\"; filename=\"firmware.bin\""))
        assertArrayEquals(file.bytes, body.copyOfRange(start, start + file.bytes.size))
        val boundary = Regex("boundary=(\\S+)").find(head)!!.groupValues[1]
        assertEquals("\r\n--$boundary--\r\n", text.substring(start + file.bytes.size))
        assertEquals(100, progress.last())
        assertEquals(progress.sorted(), progress)
    }

    @Test
    fun `refusals are errors`() {
        serve("""{"status": "mismatch", "msg": "<b>Current target:</b> X"}""")
        val error = assertThrows(UploadException::class.java) { client.upload(file) {} }
        assertTrue(error.message!!.contains("another target"))
    }

    @Test
    fun `device errors are passed on`() {
        serve("""{"status": "error", "msg": "Not enough data uploaded!"}""")
        val error = assertThrows(UploadException::class.java) { client.upload(file) {} }
        assertTrue(error.message!!.contains("Not enough data uploaded!"))
    }

    @Test
    fun `no answer after the whole file leaves the result open`() {
        serve(null)
        assertFalse(client.upload(file) {})
        assertEquals(1, requests)
    }

    @Test
    fun `a connection lost midway is an error and is not repeated`() {
        serve(null, limit = 200_000)
        val error = assertThrows(UploadException::class.java) { client.upload(file) {} }
        assertTrue(error.message!!.startsWith("Sending stopped at"))
        assertEquals(1, requests)
    }
}
