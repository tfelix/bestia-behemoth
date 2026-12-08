package net.bestia.zone.pantheon

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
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
import net.bestia.zone.pantheon.persistence.RaisedSanctuaryRepository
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
  private val sanctuaries = mockk<RaisedSanctuaryRepository> {
    every { findAll() } returns emptyList()
    every { save(any()) } answers { firstArg() }
  }
  private val raised = RaisedIdols(repository, sanctuaries)
  private val standing = WorldObjectSite(StaticEntityKind.TEMPLE_IDOL, 0, AT, 4, 30, 0f)
  private val furnishings = mockk<TempleFurnishings> { every { idolOf(RUIN) } returns standing }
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
    rows += RaisedIdol(RUIN.index)

    assertTrue(RaisedIdols(repository, sanctuaries).isRaised(RUIN))
  }

  @Test
  fun `a stamped-out cult's sanctuary is a shrine of its own`() {
    assertTrue(raised.record(Actor(ActorType.SITE, 9)))

    assertFalse(raised.isRaised(RUIN), "the ruin with the same index still lies fallen")
    verify { sanctuaries.save(any()) }
  }

  private companion object {
    val RUIN = Actor(ActorType.SETTLEMENT, 9)
    val AT = Vec3L(20, 40, 5)
  }
}
