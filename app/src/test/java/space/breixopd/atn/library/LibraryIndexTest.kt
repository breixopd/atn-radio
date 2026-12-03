package space.breixopd.atn.library

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryIndexTest {
    @Test
    fun loadAndConcurrentImportsAndRemovalShareOneSnapshot() = runBlocking {
        repeat(64) {
            val old = track("A")
            val first = track("B")
            val second = track("C")
            var persisted = listOf(old)
            val copies = mutableSetOf(old, first, second)
            val loadStarted = CountDownLatch(1)
            val finishLoad = CountDownLatch(1)
            var reads = 0
            val index = LibraryIndex(
                read = {
                    reads++
                    loadStarted.countDown()
                    check(finishLoad.await(5, TimeUnit.SECONDS))
                    persisted
                },
                write = { persisted = it },
                removeCopy = { copies.remove(it) },
            )

            val load = async(Dispatchers.IO) { index.load() }
            check(loadStarted.await(5, TimeUnit.SECONDS))
            val writes = listOf(
                async(Dispatchers.IO) { index.add(listOf(first)) },
                async(Dispatchers.IO) { index.add(listOf(second)) },
                async(Dispatchers.IO) { index.remove(old.id) },
            )
            finishLoad.countDown()
            load.await()
            writes.awaitAll()

            assertEquals(1, reads)
            assertEquals(setOf(first, second), persisted.toSet())
            assertEquals(persisted, index.tracks.value)
            assertEquals(setOf(first, second), copies)
            val reopened = LibraryIndex({ persisted }, { error("unexpected write") }, { error("unexpected unlink") })
            reopened.load()
            assertEquals(persisted, reopened.tracks.value)
        }
    }

    @Test
    fun failedCommitDoesNotPublishOrUnlinkAnExistingCopy() = runBlocking {
        val old = track("A")
        val copied = track("B")
        val persisted = listOf(old)
        val privateCopies = mutableSetOf(old, copied)
        val index = LibraryIndex(
            read = { persisted },
            write = { throw IOException("simulated write failure") },
            removeCopy = { privateCopies.remove(it) },
        )

        assertTrue(runCatching { index.add(listOf(copied)) }.exceptionOrNull() is IOException)
        assertTrue(runCatching { index.remove(old.id) }.exceptionOrNull() is IOException)
        assertEquals(persisted, index.tracks.value)
        assertEquals(setOf(old, copied), privateCopies)
    }

    @Test
    fun unreadableExistingSnapshotCannotBeOverwritten() = runBlocking {
        var writes = 0
        var unlinks = 0
        val index = LibraryIndex(
            read = { throw IOException("simulated read failure") },
            write = { writes++ },
            removeCopy = { unlinks++; true },
        )

        assertTrue(runCatching { index.add(listOf(track("B"))) }.exceptionOrNull() is IOException)
        assertTrue(runCatching { index.remove("A") }.exceptionOrNull() is IOException)
        assertEquals(0, writes)
        assertEquals(0, unlinks)
    }

    @Test
    fun copyUnlinkFollowsSuccessfulIndexCommit() = runBlocking {
        val old = track("A")
        var persisted = listOf(old)
        val index = LibraryIndex(
            read = { persisted },
            write = { persisted = it },
            removeCopy = { row ->
                assertEquals(old, row)
                assertTrue(persisted.isEmpty())
                false
            },
        )

        assertEquals(false, index.remove(old.id))
        assertEquals(persisted, index.tracks.value)
        assertTrue(index.tracks.value.isEmpty())
    }

    private fun track(id: String) = ImportedTrack(id = id, title = "Same title", fileName = "$id.wav")
}
