package net.bestia.zone.travel

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.navigation.NavigationService
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class LegRefinerTest {

  private val aim = Vec3L(40, 0, 0)
  private var way: List<Vec3L>? = null
  private val navigation = mockk<NavigationService> {
    every { withinSearchSpan(any(), any()) } returns aim
    every { pathOutsideBudget(any(), any()) } answers { way }
    every { stepsToward(any(), any(), any()) } returns emptyList()
  }
  private val config = TravelConfig()
  private val budget = TravelBudget(config)
  private val refiner = LegRefiner(navigation, budget, config)
  private val world = testWorld()
  private val traveller = world.createEntity { }
  private val journey = Journey(listOf(aim), JourneyOrder.PLAYER)

  @Test
  fun `a search that found nothing is not repeated every tick`() {
    walk(seconds = 10)

    verify(atMost = 15) { navigation.pathOutsideBudget(any(), any()) }
    verify(atLeast = 10) { navigation.pathOutsideBudget(any(), any()) }
  }

  @Test
  fun `the way is taken within a second once it is open`() {
    walk(seconds = 10)
    way = listOf(Vec3L(1, 0, 0))

    walk(seconds = 1)

    assertEquals(way?.first(), world.get(traveller, Path::class)?.path?.first())
  }

  private fun walk(seconds: Int) {
    repeat(seconds * TICKS_PER_SECOND) {
      budget.refill()
      journey.secondsSinceRefined += 1f / TICKS_PER_SECOND
      if (refiner.isDue(journey, world.get(traveller, Path::class), aim)) {
        refiner.refineNextLeg(world, traveller, journey, Vec3L(0, 0, 0), aim)
      }
    }
  }

  private companion object {
    const val TICKS_PER_SECOND = 20
  }
}
