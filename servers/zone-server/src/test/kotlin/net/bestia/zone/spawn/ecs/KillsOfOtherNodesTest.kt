package net.bestia.zone.spawn.ecs

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.EventCreature
import net.bestia.zone.entity.observe.KillDue
import net.bestia.zone.entity.observe.KillFact
import net.bestia.zone.entity.observe.KillObserver
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.session.ConnectionInfoService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KillsOfOtherNodesTest {

  private val world = testWorld()
  private val heardOnTheMaster = mutableListOf<KillFact>()
  private val heardOnThePlace = mutableListOf<KillFact>()

  private val sut = KillsOfOtherNodes(
    MasterEntityResolver(ConnectionInfoService()),
    listOf(observer(heardOnTheMaster, countsOnTheMaster = true), observer(heardOnThePlace, countsOnTheMaster = false)),
  )

  @Test
  fun `a kill arrives as it left, for the master it was left on`() {
    val copy = world.createEntity { id ->
      add(id, Master(1L))
      add(id, Ghost(OWNER))
    }
    val master = world.createEntity { id -> add(id, Master(1L)) }
    world.oweToOwner(copy, KillDue(KILL.copy(creditedMasters = setOf(copy))))

    val taken = mutableListOf<Triple<Long, Int, ByteArray>>()
    sut.take(world) { id, ownerNodeId, payload -> taken += Triple(id, ownerNodeId, payload) }
    sut.give(world, master, taken.single().third)

    assertEquals(copy to OWNER, taken.single().first to taken.single().second)
    assertEquals(listOf(KILL.copy(creditedMasters = setOf(master))), heardOnTheMaster)
    assertTrue(heardOnThePlace.isEmpty())
  }

  @Test
  fun `a kill left on a bestia counts for nobody when its master is not played on this node`() {
    val bestia = world.createEntity { id ->
      add(id, Account(7L))
      add(id, OwnedBestia(1L, 3L))
    }

    sut.give(world, bestia, KillsOfOtherNodes.encode(KILL))

    assertTrue(heardOnTheMaster.isEmpty())
  }

  private fun observer(heard: MutableList<KillFact>, countsOnTheMaster: Boolean): KillObserver {
    return object : KillObserver {
      override val reads: ComponentClassSet = emptySet()
      override val writes: ComponentClassSet = emptySet()
      override val countsOnTheMaster = countsOnTheMaster

      override fun onKill(world: World, kill: KillFact) {
        heard += kill
      }
    }
  }

  private companion object {
    const val OWNER = 32

    val KILL = KillFact(
      speciesId = 7L,
      position = Vec3L(1, 2, 3),
      creditedMasters = emptySet(),
      level = 12,
      boss = true,
      event = EventCreature("Rift", 5L),
      denFeatureId = 99L,
      damageShares = mapOf(41L to 0.25f, 42L to 0.75f),
    )
  }
}
