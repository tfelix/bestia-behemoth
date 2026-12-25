package net.bestia.zone.postal.office

import io.mockk.mockk
import net.bestia.zone.ecs.core.WorldView
import org.junit.jupiter.api.Test
import kotlin.test.assertNull

class PostOfficeDeskGoodsTest {

  /** Not asked: a forged request with thousands of lines must not hold the world. */
  private val world = mockk<WorldView>()

  private val desk = PostOfficeDesk(
    offices = mockk(),
    postmasters = mockk(),
    masters = mockk(),
    connections = mockk(),
    jobs = mockk(),
    transactions = mockk(),
    out = mockk(),
    parcels = mockk(),
    world = world,
    itemTemplates = mockk(),
    couriers = mockk(),
    upgrades = mockk(),
  )

  @Test
  fun `a parcel that names an item twice is refused without a look at the world`() {
    val line = PostOfficeDesk.Line(playerItemId = 5, amount = 1)

    assertNull(desk.goodsIn(entityId = 1, lines = List(10_000) { line }))
  }
}
