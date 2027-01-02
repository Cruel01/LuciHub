package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.HalamanDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomMigrationChainTest {

    private fun readColumnNames(db: SupportSQLiteDatabase, table: String): Set<String> {
        val cols = linkedSetOf<String>()
        db.query("PRAGMA table_info($table)").use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow("name")
            while (cursor.moveToNext()) cols.add(cursor.getString(nameIdx))
        }
        return cols
    }

    @Test
    fun `full migration chain 3 to 12 preserves realistic user and cache data`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_chain_3_12_test.db"
        context.deleteDatabase(dbName)

        // Create a realistic v3 database containing core user tables prior to MIGRATION_3_4
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS guest_profile (
                                userId TEXT NOT NULL PRIMARY KEY,
                                displayName TEXT NOT NULL,
                                email TEXT NOT NULL,
                                avatarUrl TEXT NOT NULL,
                                chaptersRead INTEGER NOT NULL,
                                totalReadingSeconds INTEGER NOT NULL,
                                streakDays INTEGER NOT NULL,
                                xpPoints INTEGER NOT NULL,
                                unlockedBadgesCsv TEXT NOT NULL,
                                updatedAt INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS guest_library (
                                id TEXT NOT NULL PRIMARY KEY,
                                title TEXT NOT NULL,
                                normalizedKey TEXT NOT NULL,
                                synopsis TEXT NOT NULL,
                                coverUrl TEXT NOT NULL,
                                author TEXT NOT NULL,
                                status TEXT NOT NULL,
                                rating REAL NOT NULL,
                                totalChapters INTEGER NOT NULL,
                                rawTagsCsv TEXT NOT NULL,
                                normalizedGenresCsv TEXT NOT NULL,
                                sourceNamesCsv TEXT NOT NULL,
                                sourceUrlsCsv TEXT NOT NULL,
                                primarySourceId TEXT NOT NULL,
                                externalId TEXT NOT NULL,
                                favorite INTEGER NOT NULL,
                                manualEntry INTEGER NOT NULL,
                                updatedAt INTEGER NOT NULL,
                                lastUpdatedMillis INTEGER NOT NULL,
                                latestChapterLabel TEXT NOT NULL,
                                recentChaptersSummary TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS offline_chapters (
                                chapterKey TEXT NOT NULL PRIMARY KEY,
                                manhwaId TEXT NOT NULL,
                                manhwaTitle TEXT NOT NULL,
                                coverUrl TEXT NOT NULL,
                                chapterId TEXT NOT NULL,
                                chapterNumber REAL NOT NULL,
                                chapterTitle TEXT NOT NULL,
                                sourceName TEXT NOT NULL,
                                pagesPayload TEXT NOT NULL,
                                pageCount INTEGER NOT NULL,
                                downloadedAt INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS local_resume_positions (
                                manhwaId TEXT NOT NULL PRIMARY KEY,
                                manhwaTitle TEXT NOT NULL,
                                coverUrl TEXT NOT NULL,
                                chapterId TEXT NOT NULL,
                                chapterNumber REAL NOT NULL,
                                chapterTitle TEXT NOT NULL,
                                lastPageIndex INTEGER NOT NULL,
                                totalPages INTEGER NOT NULL,
                                readingSeconds INTEGER NOT NULL,
                                percentComplete REAL NOT NULL,
                                scrollOffsetPx INTEGER NOT NULL,
                                updatedAt INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS guest_bookmarks (
                                id TEXT NOT NULL PRIMARY KEY,
                                manhwaId TEXT NOT NULL,
                                manhwaTitle TEXT NOT NULL,
                                coverUrl TEXT NOT NULL,
                                bookmarkType TEXT NOT NULL,
                                chapterId TEXT NOT NULL,
                                chapterNumber REAL NOT NULL,
                                pageNumber INTEGER NOT NULL,
                                note TEXT NOT NULL,
                                updatedAt INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS guest_recommendations (
                                id TEXT NOT NULL PRIMARY KEY,
                                manhwaId TEXT NOT NULL,
                                title TEXT NOT NULL,
                                coverUrl TEXT NOT NULL,
                                matchScore REAL NOT NULL,
                                reason TEXT NOT NULL,
                                suggestedGenresCsv TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO guest_profile VALUES ('guest', 'Tamu LuciHub', '', '', 12, 3600, 3, 120, 'first_read', 1000)
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO guest_library VALUES (
                                'm1', 'Solo Test', 'solo test', 'Synopsis', 'https://example.com/c.jpg',
                                'Author A', 'ONGOING', 4.8, 10, 'Action', 'Action', 'Valirscan',
                                'https://valirscans.org/series/solo-test', 'src_valirscan', 'solo-test',
                                1, 0, 2000, 2000, 'Ch 10', ''
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO offline_chapters VALUES (
                                'm1__ch1', 'm1', 'Solo Test', 'https://example.com/c.jpg',
                                'ch1', 1.0, 'Chapter 1', 'Valirscan', 'https://example.com/p1.jpg', 1, 3000
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO local_resume_positions VALUES (
                                'm1', 'Solo Test', 'https://example.com/c.jpg', 'ch1', 1.0, 'Chapter 1',
                                4, 15, 240, 0.33, 1280, 4000
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO guest_bookmarks VALUES (
                                'b1', 'm1', 'Solo Test', 'https://example.com/c.jpg', 'PAGE',
                                'ch1', 1.0, 5, 'Favorite panel', 5000
                            )
                            """.trimIndent()
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        val v3Db = helper.writableDatabase
        try {
            val migrations = listOf(
                HalamanDatabase.MIGRATION_3_4,
                HalamanDatabase.MIGRATION_4_5,
                HalamanDatabase.MIGRATION_5_6,
                HalamanDatabase.MIGRATION_6_7,
                HalamanDatabase.MIGRATION_7_8,
                HalamanDatabase.MIGRATION_8_9,
                HalamanDatabase.MIGRATION_9_10,
                HalamanDatabase.MIGRATION_10_11,
                HalamanDatabase.MIGRATION_11_12
            )
            migrations.forEach { m -> m.migrate(v3Db) }

            // Verify v3 user data survived the entire 3 -> 12 chain intact
            v3Db.query("SELECT displayName FROM guest_profile WHERE userId = 'guest'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Pembaca LuciHub", c.getString(0))
            }
            v3Db.query("SELECT title, favorite, altTitlesCsv, readingStatus, coverRefererUrl FROM guest_library WHERE id = 'm1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Solo Test", c.getString(0))
                assertEquals(1, c.getInt(1))
                assertEquals("", c.getString(2))
                assertEquals("NONE", c.getString(3))
                assertEquals("", c.getString(4))
            }
            v3Db.query("SELECT chapterId, coverRefererUrl FROM offline_chapters WHERE chapterKey = 'm1__ch1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("ch1", c.getString(0))
                assertEquals("", c.getString(1))
            }
            v3Db.query("SELECT lastPageIndex, scrollOffsetPx, coverRefererUrl FROM local_resume_positions WHERE manhwaId = 'm1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(4, c.getInt(0))
                assertEquals(1280, c.getInt(1))
                assertEquals("", c.getString(2))
            }
            v3Db.query("SELECT note, coverRefererUrl FROM guest_bookmarks WHERE id = 'b1'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Favorite panel", c.getString(0))
                assertEquals("", c.getString(1))
            }

            // Verify new tables introduced across v6..v12 exist with expected columns
            assertTrue("parserVersion" in readColumnNames(v3Db, "chapter_cache_meta"))
            assertTrue("accessState" in readColumnNames(v3Db, "cached_chapters"))
            assertTrue("candidatesPayloadJson" in readColumnNames(v3Db, "pending_page_checkpoints"))
            assertTrue("state" in readColumnNames(v3Db, "source_candidate_states"))
            assertTrue("chapterKey" in readColumnNames(v3Db, "pending_unlock_chapters"))
        } finally {
            v3Db.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `wal checkpoint helper runs cleanly on live database`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, HalamanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            HalamanDatabase.checkpointWalTruncate(db)
            // Verify schema still readable after checkpoint call
            db.openHelper.writableDatabase.query("SELECT 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(1, c.getInt(0))
            }
        } finally {
            db.close()
        }
    }
}
