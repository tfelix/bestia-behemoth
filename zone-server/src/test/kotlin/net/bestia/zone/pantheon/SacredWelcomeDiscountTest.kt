package net.bestia.zone.pantheon

import net.bestia.zone.economy.PersonalPrice
import net.bestia.zone.ecs.core.testWorld
import kotlin.test.Test
import kotlin.test.assertEquals

class SacredWelcomeDiscountTest {

  private val world = testWorld()
  private val discount = SacredWelcomeDiscount()

  @Test
  fun `the welcoming town asks less`() {
    val master = world.createEntity { id -> add(id, SacredWelcome(settlement = 3)) }

    val price = discount.adjust(world, master, settlement = 3, PersonalPrice(1.0, 1.0))

    assertEquals(0.95, price.buyFactor, 1e-9)
    assertEquals(1.0, price.sellFactor, 1e-9)
  }

  @Test
  fun `another town asks the usual`() {
    val master = world.createEntity { id -> add(id, SacredWelcome(settlement = 3)) }

    val price = discount.adjust(world, master, settlement = 4, PersonalPrice(1.0, 1.0))

    assertEquals(1.0, price.buyFactor, 1e-9)
  }

  @Test
  fun `the discount stays inside the spread a shop keeps`() {
    val master = world.createEntity { id -> add(id, SacredWelcome(settlement = 3)) }

    val price = discount.adjust(world, master, settlement = 3, PersonalPrice(0.88, 1.0))

    assertEquals(PersonalPrice.MIN_BUY_FACTOR, price.buyFactor, 1e-9)
  }
}
