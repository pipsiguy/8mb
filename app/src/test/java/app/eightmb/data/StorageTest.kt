package app.eightmb.data

import app.eightmb.data.Storage.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rule that stops the app growing: old results expire, and at most a few are kept. */
class StorageTest {
    private val now = 10_000_000_000L
    private val minute = 60_000L

    private fun names(entries: List<Entry>) = entries.map { it.name }.toSet()

    @Test
    fun `recent results are kept`() {
        val files = listOf(Entry("a", now - 1 * minute), Entry("b", now - 20 * minute))
        assertTrue(Storage.expired(files, now).isEmpty())
    }

    @Test
    fun `results older than half an hour are deleted`() {
        val files = listOf(Entry("fresh", now - 5 * minute), Entry("stale", now - 31 * minute))
        assertEquals(setOf("stale"), names(Storage.expired(files, now)))
    }

    @Test
    fun `only the newest three survive a burst`() {
        val files = (1..10).map { Entry("f$it", now - it * 1000L) }
        assertEquals((4..10).map { "f$it" }.toSet(), names(Storage.expired(files, now)))
    }

    @Test
    fun `storage is bounded no matter how many videos are compressed`() {
        // What the app does per video: make room, then write the new result.
        val kept = mutableListOf<Entry>()
        var clock = now
        repeat(500) { i ->
            clock += 20_000
            kept -= Storage.expired(kept, clock, keep = Storage.KEEP_COUNT - 1).toSet()
            kept += Entry("f$i", clock)
            assertTrue(kept.size <= Storage.KEEP_COUNT)
        }
        assertEquals(Storage.KEEP_COUNT, kept.size)
    }

    @Test
    fun `everything is gone once the app has been idle`() {
        val files = (1..3).map { Entry("f$it", now - it * minute) }
        assertEquals(3, Storage.expired(files, now + 60 * minute).size)
    }

    @Test
    fun `nothing to delete when there is nothing there`() {
        assertTrue(Storage.expired(emptyList(), now).isEmpty())
    }
}
