package net.bestia.zone.master.bestia

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.account.persistence.PlayerBestia
import net.bestia.zone.account.persistence.PlayerBestiaRepository
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.session.ConnectionInfoService
import org.junit.jupiter.api.Test

class OwnedBestiaSpawnServiceTest {

  private val ecs = testWorld()
  private val view = mockk<WorldView> { every { read<Any?>(any()) } answers { firstArg<World.() -> Any?>().invoke(ecs) } }
  private val here = bestiaAt(Vec3L(1, 1, 0), id = 1L)
  private val elsewhere = bestiaAt(Vec3L(9_000, 1, 0), id = 2L)
  private val rows = mockk<PlayerBestiaRepository> {
    every { findAllByMasterIdAndStoredAtIsNull(MASTER) } returns listOf(here, elsewhere)
  }
  private val spawner = mockk<PlayerBestiaEntitySpawner>(relaxed = true)
  private val ownGround = mockk<OwnedCells> {
    every { owns(here.position) } returns true
    every { owns(elsewhere.position) } returns false
  }
  private val service = OwnedBestiaSpawnService(rows, spawner, ConnectionInfoService(), view, ownGround)

  @Test
  fun `a bestia that stands on another node's ground is not spawned here`() {
    service.bringBack(ACCOUNT, MASTER)

    verify(exactly = 1) { spawner.spawnPlayerBestia(here) }
    verify(exactly = 0) { spawner.spawnPlayerBestia(elsewhere) }
  }

  private fun bestiaAt(position: Vec3L, id: Long): PlayerBestia {
    return mockk {
      every { this@mockk.id } returns id
      every { this@mockk.position } returns position
    }
  }

  private companion object {
    const val ACCOUNT = 7L
    const val MASTER = 70L
  }
}
