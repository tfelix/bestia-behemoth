package net.bestia.zone.world.stream

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.message.ChunkFanOut
import net.bestia.zone.world.residency.ChunkResidency
import org.junit.jupiter.api.Test

class ChunkStreamWholeChangeTest {

  private val chunkResidency = ChunkResidency()
  private val subscriptions = ChunkSubscriptionService(chunkResidency)
  private val snapshot = mockk<ChunkDataSMSG>(relaxed = true)
  private val chunkService = mockk<ChunkService>(relaxed = true) {
    every { normalise(any()) } answers { firstArg() }
    every { dataMessageFor(CHUNK) } returns snapshot
    // A patch without edits is smaller than any chunk, so by size alone a patch would be sent.
    every { cachedPayloadSize(CHUNK, 0) } returns 4096
  }
  private val fanOut = mockk<ChunkFanOut>(relaxed = true)

  private val system = ChunkStreamSystem(
    chunkService = chunkService,
    subscriptions = subscriptions,
    residency = chunkResidency,
    inbox = ChunkStreamInbox(),
    fanOut = fanOut,
    settings = ChunkStreamConfig(),
    workers = ChunkWorkers(java.util.concurrent.Executor { it.run() }),
    groundHeight = mockk(relaxed = true),
    carveYield = mockk(relaxed = true),
  )

  @Test
  fun `a change that the edits do not describe is sent as the chunk`() {
    subscriptions.applyManifest(ACCOUNT, listOf(CHUNK), emptyList(), reset = true)
    subscriptions.markSent(ACCOUNT, CHUNK)
    every { chunkService.drainChanges() } returns listOf(
      ChunkService.ChunkChange(CHUNK, LongArray(0), fromRevision = 0, toRevision = 3, baked = false, whole = true)
    )

    system.broadcastChanges()

    verify(exactly = 1) { fanOut.fanOut(listOf(ACCOUNT), snapshot) }
    verify(exactly = 0) { fanOut.fanOut(any(), match { it is ChunkPatchSMSG }) }
  }

  private companion object {
    const val ACCOUNT = 1L
    val CHUNK = ChunkPos(2, 3)
  }
}
