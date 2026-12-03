package net.bestia.zone.economy.census

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.economy.TreasuryDirector
import net.bestia.zone.economy.WorldMoneySupply
import net.bestia.zone.economy.WorldReserve
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.persistence.AsyncJobExecutor
import kotlin.test.Test
import kotlin.test.assertEquals

class CoinCensusTest {

  private val queries = mockk<PlayerCoinQueries>()
  private val money = mockk<WorldMoneySupply> { every { npcHoldings } returns 1_000_000.0 }
  private val reserve = mockk<WorldReserve> {
    every { goldReleased } returns 50_000.0
    every { available() } returns 400_000.0
  }
  private val director = mockk<TreasuryDirector> { every { townsHold } returns 500_000.0 }
  private val commodities = mockk<CommodityItems> { every { coinItemId() } returns COIN }
  private val inline = mockk<AsyncJobExecutor> {
    every { submit(any(), any()) } answers { secondArg<() -> Unit>().invoke() }
  }
  private val census = CoinCensus(queries, commodities, money, reserve, director, inline, EconomyConfig())

  @Test
  fun `books that agree show no drift`() {
    // 1,000,000 opening + 50,000 minted = 400,000 reserve + 500,000 towns + 150,000 players.
    every { queries.coinsHeld(COIN) } returns 150_000

    census.count(testWorld())

    assertEquals(150_000.0, census.playerCoins)
    assertEquals(0.0, census.drift)
  }

  @Test
  fun `coin that came from nowhere shows as negative drift`() {
    every { queries.coinsHeld(COIN) } returns 150_010

    census.count(testWorld())

    assertEquals(-10.0, census.drift)
  }

  private companion object {
    const val COIN = 7L
  }
}
