package net.bestia.zone.world.stream

import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.world.residency.ChunkResidency
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChunkSubscriptionServiceTest {

  private val subscriptions = ChunkSubscriptionService(ChunkResidency())

  private val a = ChunkPos(0, 0, 0)
  private val b = ChunkPos(1, 0, 0)

  @Test
  fun `a withdrawn chunk is reported to its departure listener`() {
    val seen = mutableListOf<Pair<Long, ChunkPos>>()
    subscriptions.onChunkUnsent { accountId, chunk -> seen.add(accountId to chunk) }

    subscriptions.applyManifest(1L, listOf(a, b), emptyList(), reset = true)
    subscriptions.markSent(1L, a)
    subscriptions.markSent(1L, b)

    subscriptions.applyManifest(1L, added = emptyList(), removed = listOf(a), reset = false)

    assertEquals(listOf(1L to a), seen, "only the withdrawn slab, and only for the account that held it")
  }

  @Test
  fun `a chunk that was only announced reports no departure`() {
    val seen = mutableListOf<ChunkPos>()
    subscriptions.onChunkUnsent { _, chunk -> seen.add(chunk) }

    subscriptions.applyManifest(1L, listOf(a), emptyList(), reset = true)
    subscriptions.applyManifest(1L, added = emptyList(), removed = listOf(a), reset = false)

    assertTrue(seen.isEmpty(), "nothing was ever sent, so nothing left")
  }

  /**
   * An account being forgotten has no client left to tell, so its releases must stay silent - otherwise a
   * logout emits a departure for every chunk in the view volume to a session that is already gone.
   */
  @Test
  fun `forgetting an account reports no departures`() {
    val seen = mutableListOf<ChunkPos>()
    subscriptions.onChunkUnsent { _, chunk -> seen.add(chunk) }

    subscriptions.markSent(1L, a)
    subscriptions.markSent(1L, b)

    subscriptions.forget(1L)

    assertTrue(seen.isEmpty(), "forget is not a departure")
    assertTrue(subscriptions.subscribersOf(a).isEmpty(), "but it still releases the subscription")
  }

  @Test
  fun `announcing authorises a request but does not make the client a patch recipient`() {
    subscriptions.applyManifest(1L, added = listOf(a), removed = emptyList(), reset = true)

    assertTrue(subscriptions.isAnnouncedTo(1L, a), "an offered chunk may be requested")
    assertTrue(
      subscriptions.subscribersOf(a).isEmpty(),
      "a client that has not been sent the payload cannot apply a patch to it"
    )

    subscriptions.markSent(1L, a)

    assertEquals(setOf(1L), subscriptions.subscribersOf(a))
  }

  @Test
  fun `withdrawing a chunk also stops its patches`() {
    subscriptions.applyManifest(1L, listOf(a, b), emptyList(), reset = true)
    subscriptions.markSent(1L, a)
    subscriptions.markSent(1L, b)

    subscriptions.applyManifest(1L, added = emptyList(), removed = listOf(a), reset = false)

    assertFalse(subscriptions.isAnnouncedTo(1L, a))
    assertTrue(
      subscriptions.subscribersOf(a).isEmpty(),
      "a client told to forget a chunk must not go on receiving edits for it"
    )
    assertEquals(setOf(1L), subscriptions.subscribersOf(b), "the other chunk is untouched")
  }

  @Test
  fun `a reset clears what was held rather than adding to it`() {
    subscriptions.applyManifest(1L, listOf(a), emptyList(), reset = true)
    subscriptions.markSent(1L, a)

    subscriptions.applyManifest(1L, listOf(b), emptyList(), reset = true)

    assertFalse(subscriptions.isAnnouncedTo(1L, a), "a reset supersedes everything, not just what it lists")
    assertTrue(
      subscriptions.subscribersOf(a).isEmpty(),
      "the reverse index must not keep an account against a chunk that left its set - that leak would show " +
          "up as patches for terrain the client discarded"
    )
    assertTrue(subscriptions.isAnnouncedTo(1L, b))
  }

  @Test
  fun `many accounts share one chunk and are tracked independently`() {
    val accounts = (1L..30L).toList()

    accounts.forEach {
      subscriptions.applyManifest(it, listOf(a), emptyList(), reset = true)
      subscriptions.markSent(it, a)
    }

    assertEquals(accounts.toSet(), subscriptions.subscribersOf(a))

    subscriptions.forget(7L)

    assertEquals(29, subscriptions.subscribersOf(a).size)
    assertFalse(7L in subscriptions.subscribersOf(a))
  }

  @Test
  fun `forgetting a connection leaves nothing behind`() {
    subscriptions.applyManifest(1L, listOf(a, b), emptyList(), reset = true)
    subscriptions.markSent(1L, a)
    subscriptions.setAnchor(1L, a)

    subscriptions.forget(1L)

    assertEquals(0, subscriptions.trackedAccounts)
    assertTrue(subscriptions.announcedTo(1L).isEmpty())
    assertTrue(subscriptions.sentTo(1L).isEmpty())
    assertTrue(subscriptions.subscribersOf(a).isEmpty())
    assertTrue(subscriptions.subscribersOfColumn(a.x, a.y).isEmpty())
    assertEquals(null, subscriptions.anchorOf(1L))
  }

  /**
   * The column index refcounts, and that is the whole reason it is a count rather than a set: a player
   * standing in a cave holds several slabs of one column at once, and dropping them one at a time must not
   * make them stop being a holder until the last one goes.
   */
  @Test
  fun `a column holder survives losing all but one of its slabs`() {
    val surface = ChunkPos(4, 5, 0)
    val middle = ChunkPos(4, 5, 1)
    val deep = ChunkPos(4, 5, 2)

    subscriptions.markSent(1L, surface)
    subscriptions.markSent(1L, middle)
    subscriptions.markSent(1L, deep)
    subscriptions.markSent(2L, deep)

    assertEquals(setOf(1L, 2L), subscriptions.subscribersOfColumn(4, 5))

    subscriptions.unsend(1L, deep)
    subscriptions.unsend(1L, middle)
    assertEquals(setOf(1L, 2L), subscriptions.subscribersOfColumn(4, 5), "one slab held is still holding")

    subscriptions.unsend(1L, surface)
    assertEquals(setOf(2L), subscriptions.subscribersOfColumn(4, 5))

    subscriptions.unsend(2L, deep)
    assertTrue(subscriptions.subscribersOfColumn(4, 5).isEmpty())
  }

  /**
   * `unsend` is reached for chunks that were only ever *announced* - by `forget`, and by a `reset` manifest
   * after a teleport. Decrementing a count that was never incremented would drop a live holder.
   */
  @Test
  fun `unsending a chunk that was never sent does not disturb the column index`() {
    val surface = ChunkPos(4, 5, 0)
    val neverSent = ChunkPos(4, 5, 1)

    subscriptions.markSent(1L, surface)
    subscriptions.unsend(1L, neverSent)

    assertEquals(setOf(1L), subscriptions.subscribersOfColumn(4, 5))
  }

  @Test
  fun `column subscribers do not leak across columns`() {
    subscriptions.markSent(1L, ChunkPos(4, 5, 0))
    subscriptions.markSent(2L, ChunkPos(4, 6, 0))

    assertEquals(setOf(1L), subscriptions.subscribersOfColumn(4, 5))
    assertEquals(setOf(2L), subscriptions.subscribersOfColumn(4, 6))
    assertTrue(subscriptions.subscribersOfColumn(9, 9).isEmpty())
  }

  @Test
  fun `a chunk another node simulates is reported there and is no subscription here`() {
    val elsewhere = RecordingForeignChunks(foreign = setOf(b))
    subscriptions.leaveForeignChunksTo(elsewhere)
    val sentHere = mutableListOf<ChunkPos>()
    subscriptions.onChunkSent { _, chunk -> sentHere += chunk }

    subscriptions.markSent(1L, a)
    subscriptions.markSent(1L, b)

    assertEquals(listOf(a), sentHere)
    assertEquals(setOf(a, b), subscriptions.sentTo(1L))
    assertEquals(emptySet(), subscriptions.subscribersOf(b))
    assertEquals(listOf("watch 1 $b"), elsewhere.told)
  }

  @Test
  fun `a chunk of another node that is sent again is reported there again`() {
    val elsewhere = RecordingForeignChunks(foreign = setOf(b))
    subscriptions.leaveForeignChunksTo(elsewhere)

    subscriptions.markSent(1L, b)
    subscriptions.markSent(1L, b)
    subscriptions.unsend(1L, b)

    assertEquals(listOf("watch 1 $b", "watch 1 $b", "unwatch 1 $b"), elsewhere.told)
  }

  @Test
  fun `a chunk that is sent twice is taken off its column once`() {
    subscriptions.markSent(1L, a)
    subscriptions.markSent(1L, a)

    subscriptions.unsend(1L, a)

    assertTrue(subscriptions.subscribersOfColumn(a.x, a.y).isEmpty())
  }

  @Test
  fun `the other node hears when the chunk is let go, and when the account is gone`() {
    val elsewhere = RecordingForeignChunks(foreign = setOf(a, b))
    subscriptions.leaveForeignChunksTo(elsewhere)
    subscriptions.markSent(1L, a)
    subscriptions.markSent(1L, b)
    elsewhere.told.clear()

    subscriptions.unsend(1L, a)
    subscriptions.forget(1L)

    assertEquals(listOf("unwatch 1 $a", "unwatch 1 $b", "forgot 1"), elsewhere.told)
  }

  private class RecordingForeignChunks(private val foreign: Set<ChunkPos>) : ForeignChunks {
    val told = mutableListOf<String>()

    override fun isForeign(chunk: ChunkPos): Boolean {
      return chunk in foreign
    }

    override fun watch(accountId: Long, chunk: ChunkPos) {
      told += "watch $accountId $chunk"
    }

    override fun unwatch(accountId: Long, chunk: ChunkPos) {
      told += "unwatch $accountId $chunk"
    }

    override fun forgot(accountId: Long) {
      told += "forgot $accountId"
    }
  }
}
