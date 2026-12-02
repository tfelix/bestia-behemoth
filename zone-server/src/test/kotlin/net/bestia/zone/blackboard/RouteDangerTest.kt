package net.bestia.zone.blackboard

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.postal.office.PostOffices
import net.bestia.zone.postal.parcel.RoadDistance
import net.bestia.zone.spawn.ecs.ambient.AmbientSiteResolver
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RouteDangerTest {

  private val offices = mockk<PostOffices> {
    every { doorOf(HOME) } returns Vec3L(0, 0, 0)
    every { doorOf(AWAY) } returns Vec3L(2_000, 0, 0)
    every { doorOf(NOWHERE) } returns null
  }
  private val roads = mockk<RoadDistance> { every { km(HOME, AWAY) } returns 2.4 }

  /** Calm country with one wolf wood a kilometre out. */
  private val sites = mockk<AmbientSiteResolver> {
    every { levelsAt(any(), any()) } answers { if (firstArg<Double>() in 900.0..1_100.0) 30..42 else 5..9 }
  }

  private val danger = RouteDanger(roads, offices, sites)

  @Test
  fun `a route is as dangerous as the worst country it crosses`() {
    val route = danger.between(HOME, AWAY)!!

    assertEquals(42, route.dangerLevel)
    assertEquals(2.4, route.km)
  }

  @Test
  fun `walking time is the road at a master's walking pace`() {
    assertEquals(Duration.ofSeconds(600), danger.between(HOME, AWAY)!!.walkingTime)
  }

  @Test
  fun `a town without a post office has no route`() {
    assertNull(danger.between(HOME, NOWHERE))
  }

  private companion object {
    const val HOME = 1
    const val AWAY = 2
    const val NOWHERE = 3
  }
}
