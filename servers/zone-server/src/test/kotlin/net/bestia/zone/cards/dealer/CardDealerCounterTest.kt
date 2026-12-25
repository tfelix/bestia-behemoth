package net.bestia.zone.cards.dealer

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.cards.CardsConfig
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.economy.shop.FixedPriceSales
import net.bestia.zone.economy.shop.FixedPriceStock
import net.bestia.zone.economy.shop.ShopOfferSMSG
import net.bestia.zone.economy.shop.ShopTradeLine
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ObtainItemIntent
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CardDealerCounterTest {

  private val world = testWorld()
  private val items = mockk<ItemTemplateRegistry> {
    every { idOf("first_hunt_booster") } returns BOOSTER
    STARTERS.forEach { (identifier, id) -> every { idOf(identifier) } returns id }
    every { idOf("card_album") } returns ALBUM
    every { templateOf(any()) } returns null
  }
  private val coins = mockk<CoinPayments> { every { buy(any(), any(), any(), any(), any(), any()) } returns true }
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val boostersLeft = HashMap<Long, Int>()
  private val stocks = mockk<CardDealerStocks> {
    every { of(any()) } returns object : FixedPriceStock {
      override fun left(itemId: Long): Int? {
        return boostersLeft[itemId]
      }

      override fun sold(itemId: Long, amount: Int) {
        boostersLeft.computeIfPresent(itemId) { _, left -> left - amount }
      }
    }
  }
  private val dealer = CardDealerCounter(FixedPriceSales(items, coins, out), stocks, CardsConfig())

  private val counter = world.createEntity { id ->
    add(id, Position.fromVec3(HERE))
    add(id, CardDealer(settlementIndex = 3))
  }

  @Test
  fun `anyone may open the dealer's window, which lists the booster, the six starters and the album`() {
    val buyer = buyer(HERE + Vec3L(2, 0, 0))

    assertTrue(dealer.keeps(world, counter))
    assertNull(dealer.onInteract(world, buyer, counter))

    verify {
      out.sendToPlayer(ACCOUNT, match<ShopOfferSMSG> { offer ->
        val starters = STARTERS.values.associateWith { 2_500L }
        offer.entries.associate { it.itemId to it.buyPrice } == mapOf(BOOSTER to 1_000L, ALBUM to 5_000L) + starters
      })
    }
  }

  @Test
  fun `a buyer pays the world reserve and gets the packs`() {
    val buyer = buyer(HERE + Vec3L(2, 0, 0))

    assertNull(dealer.trade(world, buyer, counter, listOf(ShopTradeLine(BOOSTER, 2, selling = false)), -2_000L))

    val bought = slot<List<ObtainItemIntent.CreateItemIntent>>()
    verify { coins.buy(world, buyer, MASTER_ID, 2_000L, CoinSource.CARD_DEALER, capture(bought)) }
    assertEquals(BOOSTER to 2, bought.captured.single().let { it.itemId to it.amount })
  }

  @Test
  fun `the window offers what is left of the week's boosters, and nobody buys more`() {
    boostersLeft[BOOSTER] = 3
    val buyer = buyer(HERE + Vec3L(2, 0, 0))

    assertNull(dealer.trade(world, buyer, counter, listOf(ShopTradeLine(BOOSTER, 2, selling = false)), -2_000L))
    verify { out.sendToPlayer(ACCOUNT, match<ShopOfferSMSG> { offer -> offer.entries.single { it.itemId == BOOSTER }.offered == 1 }) }

    val refusal = dealer.trade(world, buyer, counter, listOf(ShopTradeLine(BOOSTER, 2, selling = false)), -2_000L)
    assertEquals(OpError.SHOP_OUT_OF_STOCK, refusal)
    verify(exactly = 1) { coins.buy(any(), any(), any(), any(), any(), any()) }
  }

  @Test
  fun `the dealer serves only who stands at the counter`() {
    assertEquals(OpError.SHOP_NONE_HERE, dealer.open(world, buyer(HERE + Vec3L(80, 0, 0)), counter))
  }

  private fun buyer(at: Vec3L): EntityId {
    return world.createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, Account(ACCOUNT))
      add(id, Master(masterId = MASTER_ID, name = "Ash"))
      add(id, Inventory(mutableListOf()))
    }
  }

  private companion object {
    val HERE = Vec3L(100, 200, 30)
    const val ACCOUNT = 7L
    const val MASTER_ID = 9L
    const val BOOSTER = 950L
    val STARTERS = listOf("fire", "water", "earth", "wind", "holy", "shadow")
      .zip(listOf(951L, 957L, 958L, 959L, 960L, 961L))
      .associate { (element, id) -> "first_hunt_${element}_starter" to id }
    const val ALBUM = 952L
  }
}
