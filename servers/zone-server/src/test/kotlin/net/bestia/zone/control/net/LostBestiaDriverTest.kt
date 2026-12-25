package net.bestia.zone.control.net

import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.aoi.ActivePlayerAOIService
import net.bestia.zone.control.ActiveEntitySMSG
import net.bestia.zone.control.EntityDriving
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.ActivePlayer
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.session.ConnectionInfoService
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LostBestiaDriverTest {

  private val world = testWorld()
  private val sessions = ConnectionInfoService()
  private val playerAoi = ActivePlayerAOIService()
  private val out = mockk<OutMessageProcessor>(relaxed = true)
  private val driving = EntityDriving(
    mockk(relaxed = true), playerAoi, out, mockk(relaxed = true), sessions, mockk(relaxed = true),
    mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
  )
  private val selection = SelectEntityHandler(sessions, driving, mockk(relaxed = true), out, mockk(relaxed = true))

  private val master = world.createEntity { id -> add(id, Position.fromVec3(MASTER_AT)) }
  private val bestia = world.createEntity { id -> add(id, Position.fromVec3(BESTIA_AT)) }

  init {
    LostBestiaDriver(sessions, selection, world).listen()
    sessions.activateSession(ACCOUNT, MASTER, master)
    sessions.registerPlayerBestiaEntity(ACCOUNT, MASTER, PLAYER_BESTIA, bestia)
  }

  @Test
  fun `a player who loses the bestia they drive sees the world around their master again`() {
    selection.handle(world, SelectEntityCMSG(ACCOUNT, bestia))

    world.destroy(bestia)
    sessions.unregisterPlayerBestiaEntity(ACCOUNT, MASTER, PLAYER_BESTIA)
    world.tick(0.05f)

    assertTrue(world.has(master, ActivePlayer::class))
    assertEquals(setOf(ACCOUNT), playerAoi.queryEntitiesInCube(MASTER_AT, 2))
    verify { out.sendToPlayer(ACCOUNT, ActiveEntitySMSG(master)) }
  }

  @Test
  fun `losing another bestia changes nothing about who is driven`() {
    selection.handle(world, SelectEntityCMSG(ACCOUNT, master))

    sessions.unregisterPlayerBestiaEntity(ACCOUNT, MASTER, PLAYER_BESTIA)
    world.tick(0.05f)

    verify(exactly = 1) { out.sendToPlayer(ACCOUNT, ActiveEntitySMSG(master)) }
  }

  private companion object {
    const val ACCOUNT = 3L
    const val MASTER = 7L
    const val PLAYER_BESTIA = 21L
    val MASTER_AT = Vec3L(0, 0, 0)
    val BESTIA_AT = Vec3L(500, 500, 0)
  }
}
