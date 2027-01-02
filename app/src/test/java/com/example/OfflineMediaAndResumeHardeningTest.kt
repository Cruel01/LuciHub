package com.example

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.HalamanDatabase
import com.example.data.local.OfflineChapterEntity
import com.example.data.local.OfflineMediaStore
import com.example.data.model.ChapterAccessState
import com.example.data.model.ChapterAccessStatus
import com.example.data.model.ChapterPage
import com.example.data.model.ChapterSummary
import com.example.data.model.ManhwaItem
import com.example.data.repository.HalamanRepository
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfflineMediaAndResumeHardeningTest {

    private fun fakePngBytes(tag: Byte, size: Int = 256): ByteArray =
        ByteArray(size) { idx -> if (idx == 0) tag else (idx % 127).toByte() }

    @Test
    fun `atomic download saves real bytes and failed replacement preserves prior chapter`() = runTest {
        val tempRoot = Files.createTempDirectory("offline_media_test").toFile()
        try {
            val mode = AtomicInteger(0) // 0 = success v1, 1 = fail on page 2
            val client = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    val url = chain.request().url.toString()
                    if (mode.get() == 1 && url.endsWith("p2.png")) {
                        return@Interceptor Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(503)
                            .message("Service Unavailable")
                            .body("fail".toResponseBody("text/plain".toMediaType()))
                            .build()
                    }
                    val marker: Byte = if (mode.get() == 0) 0x41 else 0x42
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "image/png")
                        .body(fakePngBytes(marker).toResponseBody("image/png".toMediaType()))
                        .build()
                })
                .build()

            val store = OfflineMediaStore(baseDir = tempRoot, httpClient = client)
            val pages = listOf(
                ChapterPage(0, imageUrl = "https://cdn.example.org/ch1/p1.png"),
                ChapterPage(1, imageUrl = "https://cdn.example.org/ch1/p2.png")
            )

            // 1. First download succeeds and writes real files
            val saved = store.downloadChapterPanelsAtomic("m1", "ch1", pages)
            assertEquals(2, saved.size)
            assertTrue(saved.all { it.imageUrl!!.startsWith("file://") })
            val firstFile = File(Uri.parse(saved[0].imageUrl).path!!)
            assertTrue(firstFile.exists())
            assertEquals(0x41.toByte(), firstFile.readBytes()[0])

            // 2. Replacement fails mid-way on page 2 -> prior valid v1 chapter must survive
            mode.set(1)
            var failed = false
            try {
                store.downloadChapterPanelsAtomic("m1", "ch1", pages)
            } catch (_: Exception) {
                failed = true
            }
            assertTrue("Expected partial replacement to fail", failed)
            assertTrue("Prior valid file must remain untouched", firstFile.exists())
            assertEquals(0x41.toByte(), firstFile.readBytes()[0])

            // No leftover .tmp directories
            val parent = firstFile.parentFile!!.parentFile!!
            assertTrue(parent.listFiles().orEmpty().none { it.name.contains(".tmp.") })

            // 3. Delete cleans up local files
            store.deleteChapterFiles("m1", "ch1")
            assertFalse(firstFile.exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `missing local offline files reconcile cleanly and surface redownload message`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, HalamanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = HalamanRepository(offlineDb = db, isGuest = true)
            val manhwa = ManhwaItem(id = "m_off", title = "Offline Hero")
            val chapter = ChapterSummary(
                id = "ch_off_1",
                manhwaId = "m_off",
                number = 1.0,
                title = "Chapter 1",
                sourceName = "Valirscan",
                externalUrl = "https://valirscans.org/series/offline-hero/ch/1",
                accessState = ChapterAccessState.FREE
            )
            // Seed offline row referencing a deleted file (simulates backup restore without media)
            db.offlineDao().insertChapter(
                OfflineChapterEntity(
                    chapterKey = "m_off__ch_off_1",
                    manhwaId = "m_off",
                    manhwaTitle = "Offline Hero",
                    chapterId = "ch_off_1",
                    chapterNumber = 1.0,
                    chapterTitle = "Chapter 1",
                    sourceName = "Valirscan",
                    coverUrl = "",
                    pagesPayload = "file:///nonexistent/offline_chapters/m_off/ch_off_1/page_000.img"
                )
            )

            val resEn = repo.loadChapterPagesDetailed(manhwa, chapter, preferredLang = "en")
            assertEquals(ChapterAccessStatus.EMPTY, resEn.status)
            assertTrue(resEn.pages.isEmpty())
            assertTrue(resEn.message.lowercase().contains("download"))
            // Reconciled stale DB row removed
            assertEquals(null, db.offlineDao().getChapterByKey("m_off__ch_off_1"))
        } finally {
            db.close()
        }
    }

    @Test
    fun `resume position persists page index scroll offset and chapter locally`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, HalamanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = HalamanRepository(offlineDb = db, isGuest = true)
            val manhwa = ManhwaItem(id = "m_res", title = "Resume Test")
            val chapter = ChapterSummary(
                id = "ch_res_7",
                manhwaId = "m_res",
                number = 7.0,
                title = "Chapter 7",
                sourceName = "Valirscan",
                externalUrl = "https://valirscans.org/series/resume-test/ch/7"
            )
            repo.saveReadingProgress(
                manhwa = manhwa,
                chapter = chapter,
                pageIndex = 5,
                totalPages = 20,
                scrollOffset = 1450,
                sessionDeltaSeconds = 12L,
                chapterCompleted = false,
                bookmarkCount = 0,
                activeSourceCount = 1,
                offlineCount = 0
            )
            val saved = repo.getLocalResumePosition("m_res")
            assertEquals("ch_res_7", saved?.chapterId)
            assertEquals(5, saved?.lastPageIndex)
            assertEquals(20, saved?.totalPages)
            assertEquals(1450, saved?.scrollOffset)
            assertEquals(12L, saved?.readingSeconds)
        } finally {
            db.close()
        }
    }
}
