package net.bestia.api.map

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.api.bus.ZoneClient
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.web.server.ResponseStatusException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

class ChartedBlocksCacheTest {

  private val zone = mockk<ZoneClient>()
  private val cache = ChartedBlocksCache(zone, SimpleMeterRegistry())

  @Test
  fun `an answer still on its way when the charts change is not kept`() {
    val asked = CountDownLatch(1)
    val mayAnswer = CountDownLatch(1)
    every { zone.ask(ACCOUNT, QUERY) } answers {
      asked.countDown()
      mayAnswer.await(10, TimeUnit.SECONDS)
      blocks(1)
    } andThen blocks(1, 2)

    val before = CompletableFuture.supplyAsync { cache.of(ACCOUNT, MASTER) }
    asked.await(10, TimeUnit.SECONDS)
    cache.forget(MASTER)
    mayAnswer.countDown()
    before.get(10, TimeUnit.SECONDS)

    assertEquals(setOf(1L, 2L), cache.of(ACCOUNT, MASTER).blocks)
  }

  @Test
  fun `a refusal is passed on as it is and not kept`() {
    every { zone.ask(ACCOUNT, QUERY) } returns BusReply.of("1", BusReply.Status.NOT_FOUND) andThen blocks(1)

    val refused = assertThrows<ResponseStatusException> { cache.of(ACCOUNT, MASTER) }

    assertEquals(404, refused.statusCode.value())
    assertEquals(setOf(1L), cache.of(ACCOUNT, MASTER).blocks)
    cache.of(ACCOUNT, MASTER)
    verify(exactly = 2) { zone.ask(ACCOUNT, QUERY) }
  }

  private fun blocks(vararg keys: Long): BusReply {
    return BusReply.ok("1", ZoneAnswer.ChartedBlocks(4096.0, keys.toSet()))
  }

  private companion object {
    const val ACCOUNT = 5L
    const val MASTER = 7L
    val QUERY = ZoneQuery.MapCoverage(MASTER)
  }
}
