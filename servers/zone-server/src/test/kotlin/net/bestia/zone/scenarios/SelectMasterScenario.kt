package net.bestia.zone.scenarios

import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.master.net.SelectMasterCMSG
import net.bestia.zone.account.persistence.findByIdOrThrow
import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.NoActiveSessionException
import net.bestia.zone.logout.ecs.DisconnectProtection
import net.bestia.zone.logout.ecs.LogoutIntent
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired

/**
 * A master is only ever selected by the account that owns it, and only into a session that has none yet.
 *
 * The test profile keeps the logout window short because an earlier scenario can leave account 1's master
 * protected in the world.
 */
class SelectMasterScenario : BestiaNoSocketScenario(autoClientConnect = false) {

  @Autowired
  private lateinit var connectionInfoService: ConnectionInfoService

  @Autowired
  private lateinit var masterRepository: MasterRepository

  @Autowired
  private lateinit var world: WorldView

  @Test
  @Order(1)
  fun `another account's master cannot be selected`() {
    val foreignMasterId = testData.account1.masterIds.first()
    val foreignEntityId = masterRepository.findByIdOrThrow(foreignMasterId).entityId
    await { assertFalse(world.read { isAlive(foreignEntityId) }, "left over from an earlier scenario") }

    clientPlayer2.connect()
    clientPlayer2.sendMessage(SelectMasterCMSG(clientPlayer2.connectedPlayerId, foreignMasterId))

    assertFalse(world.read { isAlive(foreignEntityId) }, "a foreign master must not be spawned")
    assertThrows<NoActiveSessionException> {
      connectionInfoService.getMasterId(clientPlayer1.connectedPlayerId)
    }
  }

  @Test
  @Order(2)
  fun `a second master cannot be selected while one is active`() {
    val activeMasterId = testData.account1.masterIds[0]
    val otherMasterId = testData.account1.masterIds[1]
    val otherEntityId = masterRepository.findByIdOrThrow(otherMasterId).entityId

    clientPlayer1.connect(activeMasterId)
    clientPlayer1.sendMessage(SelectMasterCMSG(clientPlayer1.connectedPlayerId, otherMasterId))

    assertFalse(world.read { isAlive(otherEntityId) }, "a second master must not be spawned next to the active one")
    assertEquals(activeMasterId, connectionInfoService.getMasterId(clientPlayer1.connectedPlayerId))
  }

  /**
   * A reload from the database would roll the master back to its last save and revive it if it died since,
   * so a master that is still in the world is picked up again as it is.
   */
  @Test
  @Order(3)
  fun `re-selecting a master that is still in the world re-attaches to it`() {
    val masterId = testData.account3.masterIds.first()
    val accountId = clientPlayer3.connectedPlayerId

    clientPlayer3.connect(masterId)
    val entityId = connectionInfoService.getSelectedMasterEntityId(accountId)
    world.modify(entityId) { id ->
      add(id, NeverPersisted)
      add(id, LogoutIntent())
      add(id, DisconnectProtection(remainingSeconds = 20f))
    }
    connectionInfoService.deactivateSession(accountId)

    clientPlayer3.sendMessage(SelectMasterCMSG(accountId, masterId))

    assertTrue(world.read { has(entityId, NeverPersisted::class) }, "the live entity must be kept, not reloaded")
    assertFalse(world.read { has(entityId, LogoutIntent::class) }, "picking the master back up ends its logout")
    assertFalse(world.read { has(entityId, DisconnectProtection::class) }, "and its disconnect protection")
    assertEquals(entityId, connectionInfoService.getSelectedMasterEntityId(accountId))
  }

  /** Repeated, because it is about a selection that starts just before the tick that takes the master out of the world. */
  @Test
  @Order(4)
  fun `a master selected right after it left stands where it left`() {
    val masterId = testData.account3.masterIds.first()
    val spots = listOf(positionX(), positionX() + 1)

    val stoodElsewhere = (1..RELOGS).filter { round ->
      val leftAt = spots[round % spots.size]
      world.modify(masterEntity()) { id -> getOrThrow(id, Position::class).x = leftAt }

      clientPlayer3.disconnect()
      clientPlayer3.connect(masterId)

      positionX() != leftAt
    }

    assertEquals(emptyList<Int>(), stoodElsewhere, "the relogs that brought back an earlier save")
  }

  private fun masterEntity(): EntityId {
    return connectionInfoService.getSelectedMasterEntityId(clientPlayer3.connectedPlayerId)
  }

  private fun positionX(): Long {
    return world.read { getOrThrow(masterEntity(), Position::class).x }
  }

  private object NeverPersisted : Component

  private companion object {
    /** About 10 ms each. One in twenty meets that moment. */
    const val RELOGS = 400
  }
}
