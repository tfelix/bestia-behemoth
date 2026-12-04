package net.bestia.zone.townsfolk.smith

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.battle.gear.WeaponType
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.economy.EconomyConfig
import net.bestia.zone.economy.SettlementEconomyService
import net.bestia.zone.economy.SettlementMarket
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.repair.GearMender
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.townsfolk.smith.SmithRepairService.Outcome
import net.bestia.zone.townsfolk.smith.SmithRepairService.Quote
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class SmithRepairServiceTest {

  private val world = testWorld()

  private val market = mockk<SettlementMarket> {
    every { priceOf("iron_ingot") } returns 40.0
    every { priceOf("charcoal") } returns 4.0
    every { priceOf("weapon_repair_kit") } returns 180.0
    every { priceOf("armor_repair_kit") } returns 180.0
  }

  private val economy = mockk<SettlementEconomyService> {
    every { marketOf(TOWN) } returns market
    every { marketOf(WILDERNESS) } returns null
  }

  private val templates = mockk<ItemTemplateRegistry> {
    every { templateOf(SWORD) } returns ItemTemplateRegistry.Template(
      id = SWORD, baseLevel = 1, weight = 1, stackable = false, maxDurability = MAX_DURABILITY,
      material = ItemMaterial.METAL, weaponType = WeaponType.SWORD
    )
  }

  private val inventoryService = mockk<InventoryService>(relaxed = true)

  private val asyncJobExecutor = mockk<AsyncJobExecutor> {
    every { submit(any<Long>(), any()) } answers { secondArg<() -> Unit>().invoke() }
  }

  private val coins = mockk<CoinPayments> {
    every { pay(any(), any(), any(), any(), any()) } returns true
  }

  private val service = SmithRepairService(
    economy, GearMender(templates, inventoryService, asyncJobExecutor), coins, EconomyConfig()
  )

  @Test
  fun `each worn piece costs one and a half times the town's iron and charcoal`() {
    val player = givenPlayer(sword(uniqueId = 1, durability = 10), sword(uniqueId = 2, durability = 0))

    // 1.5 x (40 + 4) = 66 a piece.
    assertEquals(Quote(pieces = 2, total = 132), service.quote(world, player, TOWN))
  }

  @Test
  fun `a piece never costs more than a repair kit in that town`() {
    every { market.priceOf("iron_ingot") } returns 150.0
    val player = givenPlayer(sword(uniqueId = 1, durability = 10))

    assertEquals(180L, service.quote(world, player, TOWN)?.total)
  }

  @Test
  fun `a place without a market has no smith to quote`() {
    val player = givenPlayer(sword(uniqueId = 1, durability = 10))

    assertNull(service.quote(world, player, WILDERNESS))
  }

  @Test
  fun `the quoted price goes to the reserve and every worn piece is whole again`() {
    val player = givenPlayer(sword(uniqueId = 1, durability = 10), sword(uniqueId = 2, durability = 0))

    assertEquals(Outcome.Done(pieces = 2), service.repair(world, player, TOWN, quotedTotal = 132))

    verify { coins.pay(world, player, MASTER_ID, 132, CoinSource.REPAIR) }
    assertEquals(listOf(MAX_DURABILITY, MAX_DURABILITY), durabilitiesOf(player))
  }

  @Test
  fun `a price the player was not shown is quoted again, not charged`() {
    val player = givenPlayer(sword(uniqueId = 1, durability = 10))

    assertEquals(Outcome.PriceChanged(Quote(pieces = 1, total = 66)), service.repair(world, player, TOWN, quotedTotal = 50))

    verify(exactly = 0) { coins.pay(any(), any(), any(), any(), any()) }
  }

  @Test
  fun `nothing is mended when the bag lacks the coins`() {
    every { coins.pay(any(), any(), any(), any(), any()) } returns false
    val player = givenPlayer(sword(uniqueId = 1, durability = 10))

    assertEquals(Outcome.CannotAfford(total = 66), service.repair(world, player, TOWN, quotedTotal = 66))

    assertEquals(listOf(10), durabilitiesOf(player))
  }

  @Test
  fun `whole gear is not charged for`() {
    val player = givenPlayer(sword(uniqueId = 1, durability = MAX_DURABILITY))

    assertEquals(Outcome.NothingToMend, service.repair(world, player, TOWN, quotedTotal = 0))
  }

  @Test
  fun `one order takes at most twenty pieces`() {
    val player = givenPlayer(*Array(25) { sword(uniqueId = it + 1L, durability = 10) })

    assertEquals(SmithRepairService.MAX_PIECES_PER_ORDER, service.quote(world, player, TOWN)?.pieces)
  }

  @Test
  fun `a price factor below the shop markup is refused at boot`() {
    assertThrows<IllegalArgumentException> { EconomyConfig.Repair(priceFactor = 1.1) }
  }

  private fun givenPlayer(vararg items: Inventory.Item) = world.createEntity { id ->
    add(id, Master(masterId = MASTER_ID))
    add(id, Inventory(items.toMutableList()))
  }

  private fun durabilitiesOf(player: Long) = world.getOrThrow(player, Inventory::class).getItems().map { it.durability }

  private fun sword(uniqueId: Long, durability: Int) = Inventory.Item(
    itemId = SWORD, amount = 1, weight = 1, uniqueId = uniqueId, stackable = false, durability = durability,
    maxDurability = MAX_DURABILITY
  )

  private companion object {
    const val MASTER_ID = 42L
    const val SWORD = 18L
    const val MAX_DURABILITY = 100
    const val TOWN = 3
    const val WILDERNESS = 9
  }
}
