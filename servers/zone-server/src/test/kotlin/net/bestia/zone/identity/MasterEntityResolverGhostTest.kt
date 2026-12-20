package net.bestia.zone.identity

import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.session.ConnectionInfoService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MasterEntityResolverGhostTest {

  private val world = testWorld()
  private val sut = MasterEntityResolver(ConnectionInfoService())

  @Test
  fun `the copy of a bestia answers to the copy of its master`() {
    val master = copyOfMaster()
    val bestia = world.createEntity { id ->
      add(id, Account(ACCOUNT))
      add(id, OwnedBestia(MASTER, 3L))
      add(id, Ghost(OWNER))
    }

    assertEquals(master, sut.masterEntityOf(world, bestia))
    assertEquals(master, sut.masterEntityOrGhostOf(world, ACCOUNT))
  }

  @Test
  fun `a bestia of this node whose owner is away answers to nobody`() {
    copyOfMaster()
    val bestia = world.createEntity { id ->
      add(id, Account(ACCOUNT))
      add(id, OwnedBestia(MASTER, 3L))
    }

    assertNull(sut.masterEntityOf(world, bestia))
  }

  private fun copyOfMaster(): Long {
    return world.createEntity { id ->
      add(id, Master(MASTER))
      add(id, Account(ACCOUNT))
      add(id, Ghost(OWNER))
    }
  }

  private companion object {
    const val OWNER = 32
    const val ACCOUNT = 7L
    const val MASTER = 1L
  }
}
