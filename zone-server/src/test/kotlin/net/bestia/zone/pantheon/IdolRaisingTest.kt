package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.pantheon.persistence.RaisedIdol
import net.bestia.zone.pantheon.persistence.RaisedIdolRepository
import net.bestia.zone.prop.WorldObjectResidencyService
import net.bestia.zone.prop.WorldObjectSite
import net.bestia.zone.world.WorldService
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IdolRaisingTest {

  private val ecs = testWorld()
  private val fallen = ecs.createEntity { id ->
    add(id, PropPose(AT, 0f))
    add(id, StaticVisual(StaticEntityKind.FALLEN_IDOL, 4, 10))
  }
  private val view = mockk<WorldView> { every { post(any()) } answers { firstArg<World.() -> Unit>().invoke(ecs) } }

  private val rows = ArrayList<RaisedIdol>()
  private val repository = mockk<RaisedIdolRepository> {
    every { findAll() } answers { rows.toList() }
    every { save(any()) } answers { firstArg<RaisedIdol>().also { rows += it } }
  }
  private val raised = RaisedIdols(repository)
  private val standing = WorldObjectSite(StaticEntityKind.TEMPLE_IDOL, 0, AT, 4, 30, 0f)
  private val furnishings = mockk<TempleFurnishings> { every { idolOfRuin(RUIN) } returns standing }
  private val residency = mockk<WorldObjectResidencyService>(relaxed = true) {
    every { entitiesIn(1, 2) } returns longArrayOf(fallen)
  }
  private val worldService = mockk<WorldService> { every { config.chunkSize } returns 16 }

  private val raising = IdolRaising(raised, furnishings, residency, worldService, view)

  @Test
  fun `a raised idol is stored for good and stands up in the world`() {
    assertTrue(raising.raise(RUIN))

    assertTrue(raised.isRaised(RUIN))
    verify { residency.swap(any(), fallen, standing) }
    assertFalse(raising.raise(RUIN), "it stands already")
  }

  @Test
  fun `a raised idol is still standing after a restart`() {
    rows += RaisedIdol(RUIN)

    assertTrue(RaisedIdols(repository).isRaised(RUIN))
  }

  private companion object {
    const val RUIN = 9
    val AT = Vec3L(20, 40, 5)
  }
}
