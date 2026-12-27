package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.core.WebViewCookieBridge
import com.example.data.model.AdapterType
import com.example.data.model.ManhwaSource
import com.example.data.network.MultiSourceFetcher
import com.example.ui.components.ImportSeriesByUrlDialog
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ValirscanAccessAndImportTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun valirSource() = ManhwaSource(
        id = "src_valirscan",
        name = "Valirscan",
        baseUrl = "https://valirscans.org",
        adapterType = AdapterType.HEAN_CMS.name,
        enabled = false
    )

    @Test
    fun `rootOriginForUrl strips api and media subdomains to root domain`() {
        assertEquals(
            "https://valirscans.org/",
            WebViewCookieBridge.rootOriginForUrl("https://api.valirscans.org/query")
        )
        assertEquals(
            "https://valirscans.org/",
            WebViewCookieBridge.rootOriginForUrl("https://media.valirscans.org/uploads/series/a.webp")
        )
    }

    @Test
    fun `MultiSourceFetcher forwards Cloudflare cookie header on API requests`() = runTest {
        var capturedCookie: String? = null
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            capturedCookie = chain.request().header("Cookie")
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Type", "application/json")
                .body("""{"data": []}""".toResponseBody("application/json".toMediaType()))
                .build()
        }).build()

        val fetcher = MultiSourceFetcher(
            client = client,
            cookieProvider = { "cf_clearance=test-token-123" }
        )
        fetcher.fetchFromSource(valirSource(), query = "saintess", lightweightSearch = true)
        assertEquals("cf_clearance=test-token-123", capturedCookie)
    }

    @Test
    fun `fetchSeriesDraftByUrl imports Valirscan series from JSON API and maps media cover`() = runTest {
        val json = """
            {
              "id": 88,
              "title": "The Regressionist and the Blind Saintess",
              "series_slug": "the-regressionist-and-the-blind-saintess",
              "series_type": "Comic",
              "status": "Ongoing",
              "thumbnail": "uploads/series/blind-saintess.webp",
              "description": "A warrior returns to protect a blind saintess.",
              "total_chapters": 33,
              "tags": [{"name": "Fantasy"}, {"name": "Romance"}]
            }
        """.trimIndent()
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val url = chain.request().url.toString()
            val (code, body) = if (url.contains("api.valirscans.org/series/the-regressionist-and-the-blind-saintess")) {
                200 to json
            } else {
                404 to "not found"
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code == 200) "OK" else "ERR")
                .header("Content-Type", "application/json")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }).build()

        val fetcher = MultiSourceFetcher(client = client, cookieProvider = { "" })
        val res = fetcher.fetchSeriesDraftByUrl(
            "https://valirscans.org/series/the-regressionist-and-the-blind-saintess",
            listOf(valirSource())
        )
        assertTrue("Expected import success, got: ${res.exceptionOrNull()}", res.isSuccess)
        val draft = res.getOrThrow()
        assertEquals("The Regressionist and the Blind Saintess", draft.title)
        assertEquals("Valirscan", draft.sourceName)
        assertEquals("https://media.valirscans.org/uploads/series/blind-saintess.webp", draft.coverUrl)
        assertEquals(33L, draft.totalChapters)
    }

    @Test
    fun `fetchSeriesDraftByUrl falls back to OpenGraph HTML metadata when API returns 404`() = runTest {
        val html = """
            <html>
              <head>
                <meta property="og:title" content="Read Golden Spoon Online - Valir Scans" />
                <meta property="og:description" content="A fun fantasy romance story." />
                <meta property="og:image" content="uploads/series/golden-spoon.jpg" />
              </head>
              <body></body>
            </html>
        """.trimIndent()
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val url = chain.request().url.toString()
            val isHtml = url == "https://valirscans.org/series/golden-spoon"
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(if (isHtml) 200 else 404)
                .message(if (isHtml) "OK" else "ERR")
                .header("Content-Type", if (isHtml) "text/html" else "application/json")
                .body((if (isHtml) html else "{}").toResponseBody((if (isHtml) "text/html" else "application/json").toMediaType()))
                .build()
        }).build()

        val fetcher = MultiSourceFetcher(client = client, cookieProvider = { "" })
        val res = fetcher.fetchSeriesDraftByUrl("https://valirscans.org/series/golden-spoon", listOf(valirSource()))
        assertTrue(res.isSuccess)
        val draft = res.getOrThrow()
        assertEquals("Golden Spoon Online", draft.title)
        assertEquals("https://media.valirscans.org/uploads/series/golden-spoon.jpg", draft.coverUrl)
        assertEquals("A fun fantasy romance story.", draft.synopsis)
    }

    @Test
    fun `fetchSeriesDraftByUrl reports Cloudflare WebView hint on 403`() = runTest {
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(403)
                .message("Forbidden")
                .header("Content-Type", "text/html")
                .body("<html><title>Just a moment...</title></html>".toResponseBody("text/html".toMediaType()))
                .build()
        }).build()

        val fetcher = MultiSourceFetcher(client = client, cookieProvider = { "" })
        val res = fetcher.fetchSeriesDraftByUrl("https://valirscans.org/series/secret", listOf(valirSource()))
        assertFalse(res.isSuccess)
        assertTrue(res.exceptionOrNull()?.message.orEmpty().contains("Cloudflare", ignoreCase = true))
    }

    @Test
    fun `fetchSeriesDraftByUrl rejects invalid URL schemes`() = runTest {
        val fetcher = MultiSourceFetcher(cookieProvider = { "" })
        val res = fetcher.fetchSeriesDraftByUrl("javascript:alert(1)", listOf(valirSource()))
        assertTrue(res.isFailure)
    }

    @Test
    fun `ImportSeriesByUrlDialog exposes WebView verify action on Cloudflare error`() {
        var verifiedUrl = ""
        composeTestRule.setContent {
            MaterialTheme {
                ImportSeriesByUrlDialog(
                    initialUrl = "",
                    onDismiss = {},
                    onImport = { _, cb ->
                        cb(Result.failure(IllegalStateException("Situs meminta verifikasi Cloudflare.")))
                    },
                    onOpenWebView = { verifiedUrl = it }
                )
            }
        }
        composeTestRule.onNodeWithTag("import_url_submit_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("import_url_input")
            .performTextInput("https://valirscans.org/series/golden-spoon")
        composeTestRule.onNodeWithTag("import_url_submit_button").performClick()
        composeTestRule.onNodeWithTag("import_url_verify_webview_button")
            .assertIsDisplayed()
            .performClick()
        assertEquals("https://valirscans.org/series/golden-spoon", verifiedUrl)
    }
}
