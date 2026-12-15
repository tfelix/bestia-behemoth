package net.bestia.zone.cluster.watch

import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.cluster.link.LinkProtocolException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ChunkWatchTest {

  @Test
  fun `a watch survives the wire`() {
    val watch = ChunkWatch(accountId = 77L, chunk = ChunkPos(-3, 1920, 2), holds = true)

    assertEquals(watch, ChunkWatch.decode(watch.encode()))
    assertEquals(watch.copy(holds = false), ChunkWatch.decode(watch.copy(holds = false).encode()))
  }

  @Test
  fun `a watch that ends too early is refused`() {
    assertFailsWith<LinkProtocolException> { ChunkWatch.decode(ByteArray(5)) }
  }
}
