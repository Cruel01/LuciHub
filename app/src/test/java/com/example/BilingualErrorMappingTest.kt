package com.example

import com.example.core.ErrorCategory
import com.example.core.classifyError
import com.example.core.localizedErrorMessage
import com.example.core.localizedHttpErrorMessage
import kotlinx.coroutines.CancellationException
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class BilingualErrorMappingTest {

    @Test
    fun `cancellation exception returns null silently in both EN and ID`() {
        val ce = CancellationException("cancelled")
        assertEquals(ErrorCategory.CANCELLED, classifyError(ce))
        assertNull(localizedErrorMessage(ce, "en"))
        assertNull(localizedErrorMessage(ce, "id"))
    }

    @Test
    fun `all error categories classify accurately`() {
        assertEquals(ErrorCategory.TIMEOUT, classifyError(SocketTimeoutException("timed out")))
        assertEquals(ErrorCategory.DNS, classifyError(UnknownHostException("example.org")))
        assertEquals(ErrorCategory.SSL, classifyError(SSLException("handshake failed")))
        assertEquals(ErrorCategory.HTTP_429, classifyError(IOException("HTTP 429 Too Many Requests")))
        assertEquals(ErrorCategory.HTTP_5XX, classifyError(IOException("HTTP 503 Service Unavailable")))
        assertEquals(ErrorCategory.CLOUDFLARE, classifyError(IllegalStateException("cf-mitigated: challenge")))
        assertEquals(ErrorCategory.PARSER, classifyError(JSONException("unexpected token")))
        assertEquals(ErrorCategory.STORAGE, classifyError(IOException("ENOSPC: no space left on device")))
        assertEquals(ErrorCategory.AUTH_REQUIRED, classifyError(IllegalStateException("Not signed in.")))
        assertEquals(ErrorCategory.NETWORK, classifyError(IOException("connection reset")))
    }

    @Test
    fun `every non-cancelled error category returns clean EN and ID messages without cross-language leak`() {
        val indonesianMarkers = listOf("gagal", "koneksi", "periksa", "silakan", "server sedang", "terlalu banyak", "waktu")
        ErrorCategory.entries
            .filter { it != ErrorCategory.CANCELLED }
            .forEach { category ->
                val en = localizedErrorMessage(category, "en")
                val id = localizedErrorMessage(category, "id")
                assertNotNull("EN missing for $category", en)
                assertNotNull("ID missing for $category", id)
                assertTrue(en!!.isNotBlank())
                assertTrue(id!!.isNotBlank())
                indonesianMarkers.forEach { marker ->
                    assertFalse(
                        "EN message for $category leaked Indonesian word '$marker': $en",
                        en.lowercase().contains(marker)
                    )
                }
            }
    }

    @Test
    fun `http status messages distinguish 429, 403, 404, and 5xx`() {
        assertTrue(localizedHttpErrorMessage(429, "en").contains("429"))
        assertTrue(localizedHttpErrorMessage(429, "id").contains("429"))
        assertTrue(localizedHttpErrorMessage(403, "en").lowercase().contains("verification"))
        assertTrue(localizedHttpErrorMessage(403, "id").lowercase().contains("verifikasi"))
        assertTrue(localizedHttpErrorMessage(404, "en").contains("404"))
        assertTrue(localizedHttpErrorMessage(502, "en").contains("502"))
        assertTrue(localizedHttpErrorMessage(503, "id").contains("503"))
    }
}
