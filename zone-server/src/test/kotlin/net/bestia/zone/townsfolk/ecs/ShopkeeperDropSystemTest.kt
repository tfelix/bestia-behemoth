package net.bestia.zone.townsfolk.ecs

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.economy.CommodityItems
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.economy.SettlementEconomyService
import net.bestia.zone.economy.SettlementMarket
import net.bestia.zone.economy.shop.MerchantStock
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.item.loot.LootItemEntitySpawner
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.townsfolk.conversation.Speaker
import net.bestia.zone.townsfolk.conversation.SpeakerResolver
import kotlin.random.Random
import kotlin.test.Test

class ShopkeeperDropSystemTest {

  private val speakers = mockk<SpeakerResolver>()
  private val stock = mockk<MerchantStock>()
  private val economy = mockk<SettlementEconomyService>()
  private val spawner = mockk<LootItemEntitySpawner>(relaxed = true)
  private val commodities = mockk<CommodityItems> { every { coinItemId() } returns COIN }

  /** Always the top of the random range, so the drop is the whole share. */
  private val wholeShare = object : Random() {
    override fun nextBits(bitCount: Int): Int = 0
    override fun nextDouble(from: Double, until: Double): Double = until
  }

  private val world = testWorld(
    systems = listOf(
      ShopkeeperDropSystem(speakers, stock, economy, commodities, spawner, EconomyConfig(), wholeShare)
    )
  )

  init {
    every { economy.marketOf(TOWN) } returns mockk<SettlementMarket> { every { treasuryWith(0) } returns 4_000_000.0 }
    every { economy.payFor(TOWN, any()) } answers { secondArg() }
  }

  @Test
  fun `a killed shopkeeper drops their share of the town's treasury`() {
    killed(business = "bakery")
    every { stock.forBusiness("bakery") } returns setOf("bread")

    world.tick(1f)

    verify { economy.payFor(TOWN, 1_200) }
    verify { spawner.spawnLootItem(world, COIN, 1_200, any()) }
  }

  @Test
  fun `anybody else drops no coin`() {
    killed(business = null)
    every { stock.forBusiness(null) } returns null

    world.tick(1f)

    verify(exactly = 0) { economy.payFor(any(), any()) }
  }

  private fun killed(business: String?) {
    val identity = TownsfolkIdentity.of(TOWN, household = 0, member = 0)
    val victim = world.createEntity { id ->
      add(id, Townsfolk(identity))
      add(id, Dead())
      add(id, Position(0, 0, 0))
    }
    every { speakers.of(victim, identity) } returns mockk<Speaker> { every { this@mockk.business } returns business }
  }

  private companion object {
    const val COIN = 7L
    const val TOWN = 3
  }
}
