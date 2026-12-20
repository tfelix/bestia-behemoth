package net.bestia.zone.control.net

import io.mockk.mockk
import io.mockk.verify
import io.mockk.every
import net.bestia.zone.cluster.handoff.SessionSwitch
import net.bestia.zone.control.EntityDriving
import net.bestia.zone.ai.ecs.PlayerControlled
import net.bestia.zone.aoi.ActivePlayerAOIService
import net.bestia.zone.identity.ecs.ActivePlayer
import net.bestia.zone.ecs.core.World
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import net.bestia.zone.control.ActiveEntitySMSG
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.battle.ecs.exp.Exp
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.ecs.core.modify
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.Inventory

class SelectEntityHandlerTest {

  private val world: World = testWorld()
  private val sessions = ConnectionInfoService()
  private val playerAoi = ActivePlayerAOIService()
  private val out = mockk<OutMessageProcessor>(relaxed = true)

  private val driving = EntityDriving(mockk(relaxed = true), playerAoi, out, mockk(relaxed = true), sessions, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true))
  private val alone = mockk<SessionSwitch> { every { driveElsewhere(any(), any(), any()) } returns false }

  private val sut = SelectEntityHandler(sessions, driving, alone, out, mockk(relaxed = true))

  private var master: EntityId = 0
  private var bestia: EntityId = 0

  @BeforeEach
  fun setUp() {
    master = world.createEntity { id ->
      add(id, Position.fromVec3(MASTER_AT))
      add(id, ActivePlayer)
    }
    bestia = world.createEntity { id -> add(id, Position.fromVec3(BESTIA_AT)) }

    sessions.activateSession(ACCOUNT_ID, MASTER_ID, master)
    sessions.registerPlayerBestiaEntity(ACCOUNT_ID, MASTER_ID, PLAYER_BESTIA_ID, bestia)
    playerAoi.setEntityPosition(ACCOUNT_ID, MASTER_AT)
  }

  @Test
  fun `selecting an owned bestia moves control and the view onto it`() {
    assertTrue(sut.handle(world, SelectEntityCMSG(ACCOUNT_ID, bestia)))

    assertEquals(bestia, sessions.getActiveEntityId(ACCOUNT_ID))
    assertTrue(world.has(bestia, ActivePlayer::class))
    assertTrue(world.has(bestia, PlayerControlled::class))
    assertFalse(world.has(master, ActivePlayer::class))
    assertEquals(setOf(ACCOUNT_ID), playerAoi.queryEntitiesInCube(BESTIA_AT, 2))
    verify { out.sendToPlayer(ACCOUNT_ID, ActiveEntitySMSG(bestia)) }
  }

  @Test
  fun `selecting a bestia that lives on another node tells the player why it stays where it is`() {
    assertFalse(sut.handle(world, SelectEntityCMSG(ACCOUNT_ID, NOT_IN_THIS_WORLD)))

    assertEquals(master, sessions.getActiveEntityId(ACCOUNT_ID))
    verify { out.sendToPlayer(ACCOUNT_ID, OperationErrorSMSG(OpError.SELECT_BESTIA_TOO_FAR)) }
  }

  @Test
  fun `selecting an entity of this world that is not the player's is answered with nothing`() {
    val strangers = world.createEntity { id -> add(id, Position.fromVec3(BESTIA_AT)) }

    assertFalse(sut.handle(world, SelectEntityCMSG(ACCOUNT_ID, strangers)))

    verify(exactly = 0) { out.sendToPlayer(ACCOUNT_ID, any<OperationErrorSMSG>()) }
  }

  @Test
  fun `selecting a bestia sends its window state again`() {
    val exp = Exp(0, 100)
    val level = Level(1)
    val capacity = CarryCapacity(current = 0, max = 400)
    val inventory = Inventory(mutableListOf())
    world.modify(bestia) { id ->
      add(id, exp)
      add(id, level)
      add(id, capacity)
      add(id, inventory)
    }
    // Settled long ago: the push at spawn went out before the player ever looked at this bestia.
    listOf(exp, level, capacity, inventory).forEach { it.clearDirty() }

    sut.handle(world, SelectEntityCMSG(ACCOUNT_ID, bestia))

    assertTrue(exp.isDirty())
    assertTrue(level.isDirty())
    assertTrue(capacity.isDirty())
    assertTrue(inventory.isDirty(), "the client counts a bag it sees first as a seed, not as a pickup")
  }

  @Test
  fun `the master can be selected again`() {
    sut.handle(world, SelectEntityCMSG(ACCOUNT_ID, bestia))

    assertTrue(sut.handle(world, SelectEntityCMSG(ACCOUNT_ID, master)))

    assertEquals(master, sessions.getActiveEntityId(ACCOUNT_ID))
    assertTrue(world.has(master, ActivePlayer::class))
    assertFalse(world.has(bestia, ActivePlayer::class))
    assertFalse(world.has(bestia, PlayerControlled::class))
  }

  @Test
  fun `an entity the player does not own is refused`() {
    val stranger = world.createEntity { id -> add(id, Position.fromVec3(BESTIA_AT)) }

    assertFalse(sut.handle(world, SelectEntityCMSG(ACCOUNT_ID, stranger)))

    assertEquals(master, sessions.getActiveEntityId(ACCOUNT_ID))
    assertTrue(world.has(master, ActivePlayer::class))
  }

  private companion object {
    const val ACCOUNT_ID = 3L
    const val MASTER_ID = 7L
    const val PLAYER_BESTIA_ID = 21L
    const val NOT_IN_THIS_WORLD = 987_654L
    val MASTER_AT = Vec3L(0, 0, 0)
    val BESTIA_AT = Vec3L(500, 500, 0)
  }
}
