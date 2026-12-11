package net.bestia.zone.boot

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.battle.persistence.StatusEffectPersistenceService
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import kotlin.test.Test

class StatusEffectCellLoadTest {

  private val cells = CellSet.Of(setOf(0))
  private val world = testWorld()
  private val effects = mockk<StatusEffectPersistenceService>(relaxed = true)
  private val ownedCells = mockk<OwnedCells> {
    every { owns(HERE, cells) } returns true
    every { owns(THERE, cells) } returns false
  }

  @Test
  fun `only an entity that came in with the cell gets its saved effects`() {
    val cameIn = entity(HERE)
    val played = entity(HERE, account = true)
    val elsewhere = entity(THERE)
    every { effects.loadAll() } returns listOf(cameIn, played, elsewhere, NOT_IN_THE_WORLD).associateWith { emptyList() }

    StatusEffectCellLoad(effects, ownedCells).read(cells).into(world)

    verify(exactly = 1) { effects.attach(any(), any(), any()) }
    verify { effects.attach(world, cameIn, emptyList()) }
  }

  private fun entity(at: Vec3L, account: Boolean = false): EntityId {
    return world.createEntity { id ->
      add(id, Position.fromVec3(at))
      if (account) add(id, Account(1L))
    }
  }

  private companion object {
    val HERE = Vec3L(10, 10, 0)
    val THERE = Vec3L(5_000, 10, 0)
    const val NOT_IN_THE_WORLD = 999_999L
  }
}
