package com.byd.tripstats.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL

/**
 * The bot token never reaches the banner or diag.log ([redactBotToken], [telegramErrorText]), and
 * Bot API errors are read as Telegram's own JSON ([telegramResponse]). Pure JVM.
 */
class TelegramErrorTextTest {

    private val token = "123456789:AAF-x_9Qk3vLmZ0pRt7YbN2cWd5eHs8uJi4"

    @Test fun `an HTTP error's message loses the token it carries`() {
        val shown = telegramErrorText(
            IOException("Server returned HTTP response code: 400 for URL: https://api.telegram.org/bot$token/getFile?file_id=BQACAgQ")
        )
        assertFalse(shown, shown.contains(token))
        assertFalse(shown, shown.contains("AAF-x_9Qk3"))
        assertTrue(shown, shown.contains("api.telegram.org/bot•••/getFile"))
    }

    @Test fun `a file download's address loses it too`() {
        val shown = telegramErrorText(FileNotFoundException("https://api.telegram.org/file/bot$token/documents/file_7.gz"))
        assertEquals("https://api.telegram.org/file/bot•••/documents/file_7.gz", shown)
    }

    @Test fun `a known token is masked wherever it appears`() {
        assertEquals("token ••• rejected", redactBotToken("token $token rejected", token))
        assertEquals("nothing to hide", redactBotToken("nothing to hide", token))
    }

    @Test fun `an exception without a message shows its type`() {
        assertEquals("SocketTimeoutException", telegramErrorText(java.net.SocketTimeoutException()))
    }

    /**
     * What the restore used to do: read an HTTP error through inputStream. The exception names the
     * address, token included; the text the banner gets now doesn't.
     */
    @Test fun `a real HTTP error carries the address, and the banner text does not`() {
        // Telegram's answer to getFile for a file over 20 MB, to both requests below.
        val server = ServerSocket(0, 2, InetAddress.getLoopbackAddress())
        val answering = Thread {
            repeat(2) {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (reader.readLine().orEmpty().isNotEmpty()) Unit
                    val body = """{"ok":false,"error_code":400,"description":"Bad Request: file is too big"}"""
                    socket.getOutputStream().write(
                        ("HTTP/1.1 400 Bad Request\r\nContent-Type: application/json\r\n" +
                            "Content-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body").toByteArray()
                    )
                }
            }
        }.apply { isDaemon = true; start() }
        try {
            val url = URL("http://127.0.0.1:${server.localPort}/bot$token/getFile?file_id=x")
            val conn = url.openConnection() as HttpURLConnection
            val thrown = try {
                conn.inputStream.close(); null
            } catch (e: IOException) {
                e
            } finally {
                conn.disconnect()
            }
            requireNotNull(thrown)
            assertTrue("the raw message names the token", thrown.message.orEmpty().contains(token))
            assertFalse(telegramErrorText(thrown).contains(token))

            // Read as getRequest reads it: Telegram's JSON, from errorStream.
            val conn2 = url.openConnection() as HttpURLConnection
            val json = try {
                telegramResponse(conn2.responseCode, conn2.errorStream?.bufferedReader()?.use { it.readText() })
            } finally {
                conn2.disconnect()
            }
            assertFalse(json.optBoolean("ok", true))
            assertEquals("Bad Request: file is too big", telegramDescription(json))
        } finally {
            server.close()
            answering.join(1_000)
        }
    }

    @Test fun `an answer that isn't JSON becomes a failure with its HTTP status`() {
        val json = telegramResponse(502, "<html>Bad Gateway</html>")
        assertFalse(json.optBoolean("ok", true))
        assertEquals("HTTP 502", telegramDescription(json))
        assertEquals("HTTP 504", telegramDescription(telegramResponse(504, null)))
        assertTrue(telegramResponse(200, """{"ok":true,"result":{}}""").getBoolean("ok"))
    }

    @Test fun `a backup too big to download says how big, and what works instead`() {
        val text = tooBigToDownload(49_200_000)
        assertTrue(text, text.startsWith("This backup is 46.9 MB"))
        assertTrue(text, text.contains("Files tab"))
        assertTrue(tooBigToDownload(0).startsWith("This backup is over 20 MB"))
    }
}
