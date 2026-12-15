package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.bus.contract.MapMarker
import net.bestia.bus.contract.MapShape
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.cartography.marker.MapMarkers
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.heirloom.Heirloom
import net.bestia.zone.heirloom.HeirloomItems
import net.bestia.zone.heirloom.Heirlooms
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.questgen.ecs.HeirloomSearchSystem
import net.bestia.zone.questgen.offer.QuestOffers
import net.bestia.zone.treasure.TreasureShimmerSMSG
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import kotlin.math.hypot
import kotlin.test.assertTrue

class HeirloomSearchSystemTest {

  private val heirloom = Heirloom(
    site = 3, order = 1, at = Vec2d(500.0, 500.0), settlement = 4, household = 7, ancestorSeed = 99L, cause = null, house = null,
  )
  private val offers = mockk<QuestOffers> {
    every { heirloomsHeldBy(MASTER) } returns listOf(QuestOffers.Offer(PLAN, heirloomPlan(town = 4, site = 3, order = 1)))
  }
  private val heirlooms = mockk<Heirlooms> { every { at(heirloom.remains) } returns heirloom }
  private val items = mockk<HeirloomItems> { every { hasCopy(MASTER, heirloom) } returns false }
  private val markers = mockk<MapMarkers>(relaxed = true)
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val worldService = mockk<WorldService> {
    every { isLoaded } returns true
    every { generated.config.voxelSize } returns 1.0
  }
  private val world = testWorld()
  private val system = HeirloomSearchSystem(offers, heirlooms, items, markers, out, worldService)

  private fun masterAt(x: Long, y: Long) = world.createEntity { id ->
    add(id, Master(MASTER))
    add(id, Account(ACCOUNT))
    add(id, Position(x, y, 10))
  }

  @Test
  fun `a master who looks for it sees a circle that holds him, not centred on him`() {
    masterAt(0, 0)
    val drawn = slot<List<MapMarker>>()

    system.update(world, 2f)

    verify { markers.replaceLayer("heirloom-$MASTER", capture(drawn)) }
    val circle = drawn.captured.single().shape as MapShape.Circle
    val off = hypot(circle.east - heirloom.at.x, circle.north - heirloom.at.y)
    assertTrue(off < circle.radius, "the circle misses him")
    verify(exactly = 0) { out.sendToPlayer(any(), any<TreasureShimmerSMSG>()) }
  }

  @Test
  fun `the spot glints once the master stands close`() {
    masterAt(505, 495)

    system.update(world, 2f)

    verify { out.sendToPlayer(ACCOUNT, any<TreasureShimmerSMSG>()) }
  }

  @Test
  fun `a master who carries the heirloom needs no help`() {
    every { items.hasCopy(MASTER, heirloom) } returns true
    masterAt(505, 495)

    system.update(world, 2f)

    verify { markers.replaceLayer("heirloom-$MASTER", emptyList()) }
    verify(exactly = 0) { out.sendToPlayer(any(), any<TreasureShimmerSMSG>()) }
  }

  private companion object {
    const val MASTER = 77L
    const val ACCOUNT = 8L
    const val PLAN = 30L
  }
}
