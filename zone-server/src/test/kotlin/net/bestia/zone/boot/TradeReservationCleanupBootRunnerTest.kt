package net.bestia.zone.boot

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.config.ZoneConfig
import net.bestia.zone.ecs.core.SnowflakeEntityIdGenerator
import net.bestia.zone.item.persistence.ContainerSlotRepository
import org.junit.jupiter.api.Test

class TradeReservationCleanupBootRunnerTest {

  private val ownTrade = SnowflakeEntityIdGenerator(nodeId = OWN_NODE).nextId()
  private val otherNodesTrade = SnowflakeEntityIdGenerator(nodeId = OWN_NODE + 1).nextId()

  private val containerSlots = mockk<ContainerSlotRepository>(relaxed = true)
  private val zone = mockk<ZoneConfig> { every { shardId } returns OWN_NODE }
  private val sut = TradeReservationCleanupBootRunner(containerSlots, zone)

  @Test
  fun `only the trades this node opened are freed`() {
    every { containerSlots.findReservingTradeIds() } returns listOf(ownTrade, otherNodesTrade)

    sut.run()

    verify { containerSlots.clearTradeReservations(listOf(ownTrade)) }
  }

  @Test
  fun `nothing is written when no trade of this node is left`() {
    every { containerSlots.findReservingTradeIds() } returns listOf(otherNodesTrade)

    sut.run()

    verify(exactly = 0) { containerSlots.clearTradeReservations(any()) }
  }

  private companion object {
    const val OWN_NODE = 3
  }
}
