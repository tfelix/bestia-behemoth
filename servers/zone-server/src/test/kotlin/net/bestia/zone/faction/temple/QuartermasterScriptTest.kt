package net.bestia.zone.faction.temple

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.worldgen.core.Faction
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.economy.shop.FixedPriceSales
import net.bestia.zone.economy.shop.ShopOfferSMSG
import net.bestia.zone.economy.shop.ShopQuoteSMSG
import net.bestia.zone.economy.shop.ShopTradeLine
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuartermasterScriptTest {

  private val world = testWorld()
  private val temples = TempleRegistry(mockk(relaxed = true), mockk<AsyncJobExecutor>(relaxed = true))
  private val items = mockk<ItemTemplateRegistry> {
    every { idOf("rift_salt") } returns SALT
    every { templateOf(any()) } returns null
  }
  private val coins = mockk<CoinPayments> { every { buy(any(), any(), any(), any(), any(), any()) } returns true }
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val config = FactionConfig(temples = FactionConfig.Temples(quartermasterPrices = mapOf("rift_salt" to 400L)))
  private val quartermaster = QuartermasterScript(temples, FixedPriceSales(items, coins, out), config)

  private val counter = world.createEntity { id ->
    add(id, Position.fromVec3(HERE))
    add(id, TempleNpc(40L, TempleNpc.Role.QUARTERMASTER))
  }

  init {
    temples.put(Temple(40L, Faction.CHAOS, 4, HERE, 5L, Instant.EPOCH, Instant.EPOCH, standing = true))
  }

  @Test
  fun `it keeps a counter of fixed prices for the Order's members`() {
    val member = visitor(Faction.CHAOS)

    assertTrue(quartermaster.keeps(world, counter))
    assertNull(quartermaster.onInteract(world, member, counter))

    verify { out.sendToPlayer(ACCOUNT, match<ShopOfferSMSG> { it.entries.single().itemId == SALT && it.entries.single().buyPrice == 400L }) }
  }

  @Test
  fun `a rival is turned away`() {
    assertEquals(OpError.SHOP_REFUSES_YOU, quartermaster.open(world, visitor(Faction.ETERNITY), counter))
  }

  @Test
  fun `a quote adds up the fixed prices, and anything else is not stocked`() {
    val member = visitor(Faction.CHAOS)

    quartermaster.quote(world, member, counter, listOf(ShopTradeLine(SALT, 3, selling = false)))
    verify { out.sendToPlayer(ACCOUNT, ShopQuoteSMSG(counter, listOf(1_200L), -1_200L)) }

    quartermaster.quote(world, member, counter, listOf(ShopTradeLine(SALT, 3, selling = true)))
    verify { out.sendToPlayer(ACCOUNT, ShopQuoteSMSG(counter, emptyList(), 0, OpError.SHOP_NOT_STOCKED, 0)) }
  }

  @Test
  fun `a member pays the world reserve and gets the goods`() {
    val member = visitor(Faction.CHAOS)

    assertNull(quartermaster.trade(world, member, counter, listOf(ShopTradeLine(SALT, 3, selling = false)), -1_200L))

    val bought = slot<List<ObtainItemIntent.CreateItemIntent>>()
    verify { coins.buy(world, member, MASTER_ID, 1_200L, CoinSource.TEMPLE, capture(bought)) }
    assertEquals(SALT to 3, bought.captured.single().let { it.itemId to it.amount })
  }

  @Test
  fun `a member who cannot pay gets nothing`() {
    every { coins.buy(any(), any(), any(), any(), any(), any()) } returns false
    val member = visitor(Faction.CHAOS)

    val refusal = quartermaster.trade(world, member, counter, listOf(ShopTradeLine(SALT, 3, selling = false)), -1_200L)

    assertEquals(OpError.SHOP_CANNOT_AFFORD, refusal)
    assertFalse(world.has(member, ObtainItemIntent.CreateItemsIntent::class))
  }

  private fun visitor(faction: Faction): EntityId {
    return world.createEntity { id ->
      add(id, Position.fromVec3(HERE + Vec3L(2, 0, 0)))
      add(id, Account(ACCOUNT))
      add(id, Master(masterId = MASTER_ID, name = "Ash"))
      add(id, FactionMembership(faction))
      add(id, Inventory(mutableListOf()))
    }
  }

  private companion object {
    val HERE = Vec3L(100, 200, 30)
    const val ACCOUNT = 7L
    const val MASTER_ID = 9L
    const val SALT = 801L
  }
}
