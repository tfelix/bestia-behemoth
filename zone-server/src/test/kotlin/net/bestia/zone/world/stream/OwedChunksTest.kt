package net.bestia.zone.world.stream

import net.bestia.worldgen.core.ChunkPos
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OwedChunksTest {

  private val sut = OwedChunks()

  @Test
  fun `an owed chunk is offered until it is sent`() {
    sut.owe(ACCOUNT, NEAR)

    assertEquals(listOf(NEAR), offeredWhen(sends = false))
    assertEquals(listOf(NEAR), offeredWhen(sends = true))
    assertEquals(emptyList(), offeredWhen(sends = true))
    assertFalse(sut.isOwedTo(ACCOUNT))
  }

  @Test
  fun `one call sends an account no more than its share`() {
    sut.owe(ACCOUNT, NEAR)
    sut.owe(ACCOUNT, FAR)

    assertEquals(listOf(NEAR), offeredWhen(sends = true, perAccount = 1))
    assertTrue(sut.isOwedTo(ACCOUNT))
    assertEquals(listOf(FAR), offeredWhen(sends = true, perAccount = 1))
  }

  @Test
  fun `a chunk that is not ready does not hold up the next one`() {
    sut.owe(ACCOUNT, NEAR)
    sut.owe(ACCOUNT, FAR)

    val sent = ArrayList<ChunkPos>()
    sut.serve(perAccount = 1) { _, chunk -> (chunk == FAR).also { ready -> if (ready) sent += chunk } }

    assertEquals(listOf(FAR), sent)
  }

  @Test
  fun `a cancelled chunk is not offered`() {
    sut.owe(ACCOUNT, NEAR)
    sut.cancel(ACCOUNT, NEAR)

    assertEquals(emptyList(), offeredWhen(sends = true))
    assertFalse(sut.isOwedTo(ACCOUNT))
  }

  private fun offeredWhen(sends: Boolean, perAccount: Int = 10): List<ChunkPos> {
    val offered = ArrayList<ChunkPos>()
    sut.serve(perAccount) { _, chunk ->
      offered += chunk
      sends
    }

    return offered
  }

  private companion object {
    const val ACCOUNT = 7L
    val NEAR = ChunkPos(1, 1, 0)
    val FAR = ChunkPos(2, 1, 0)
  }
}
