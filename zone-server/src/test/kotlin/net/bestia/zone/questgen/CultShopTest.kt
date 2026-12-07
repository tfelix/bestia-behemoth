package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.economy.shop.FixedPriceSales
import net.bestia.zone.economy.shop.ShopTradeLine
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.fact.ecs.KnownFacts
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.questgen.cult.CultFates
import net.bestia.zone.questgen.cult.CultShop
import net.bestia.zone.questgen.cult.CultSigns
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CultShopTest {

  private val world = testWorld()
  private val knower = world.createEntity {
    add(it, KnownFacts(setOf(CultSigns.signOf(CULT_INDEX))))
    add(it, Position(10, 10, 0))
  }
  private val stranger = world.createEntity {
    add(it, KnownFacts())
    add(it, Position(10, 10, 0))
  }
  private val faithful = world.createEntity { add(it, Position(11, 10, 0)) }
  private val fates = mockk<CultFates> { every { of(CULT_INDEX) } returns CultFates.Fate.SHELTERED }
  private val sales = mockk<FixedPriceSales>(relaxed = true) {
    every { trade(any(), any(), any(), any(), any(), any(), any()) } returns null
  }
  private val honor = mockk<HonorService>(relaxed = true)

  private val shop = CultShop(fates, sales, honor, QuestgenConfig())

  @Test
  fun `a sheltered cult's faithful sell to a master who knows its sign`() {
    assertNull(shop.openFor(world, knower, faithful, CULT_INDEX))
    verify { sales.sendWindow(world, knower, faithful, any()) }
  }

  @Test
  fun `they sell nothing to a master without the sign, or before anybody sheltered them`() {
    assertEquals(OpError.SHOP_NONE_HERE, shop.openFor(world, stranger, faithful, CULT_INDEX))

    every { fates.of(CULT_INDEX) } returns null
    assertEquals(OpError.SHOP_CLOSED, shop.openFor(world, knower, faithful, CULT_INDEX))
  }

  @Test
  fun `buying from them costs honor with whoever sees it`() {
    shop.openFor(world, knower, faithful, CULT_INDEX)

    shop.trade(world, knower, faithful, listOf(ShopTradeLine(129, 1, selling = false)), expectedBalance = -40)

    verify { honor.record(world, HonorAct.TRADE_WITH_CULT, knower, any<Vec3L>(), any(), any()) }
  }

  private companion object {
    const val CULT_INDEX = 2
  }
}
