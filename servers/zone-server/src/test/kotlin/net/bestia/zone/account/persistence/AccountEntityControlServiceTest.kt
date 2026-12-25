package net.bestia.zone.account.persistence

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.cluster.handoff.MasterOrders
import net.bestia.zone.account.MasterResolver
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.battle.ecs.attack.AttackCancelService
import net.bestia.zone.battle.ecs.status.InCombat
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.battle.ecs.effects.ActiveStatusEffect
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.logout.ecs.DisconnectProtection
import net.bestia.zone.persistence.PersistAndRemove
import net.bestia.zone.util.EntityId
import net.bestia.zone.ai.ecs.PlayerControlled
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.identity.ecs.ActivePlayer
import net.bestia.zone.respawn.ecs.Respawn
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import net.bestia.zone.session.AccountDisconnectedEvent
import net.bestia.zone.control.AccountEntityControlService

/**
 * The logout button makes a player wait, so dropping the connection must not be the quicker way out of a fight.
 */
class AccountEntityControlServiceTest {

  private val world = testWorld()
  private val connections = ConnectionInfoService()
  private val master: EntityId = world.createEntity { }

  private val service = AccountEntityControlService(
    connectionInfoService = connections,
    masterResolver = mockk<MasterResolver> { every { getSelectedMasterEntityIdByAccountId(ACCOUNT) } returns master },
    savePointService = mockk(relaxed = true),
    attackCancelService = AttackCancelService(),
    playerAOIService = mockk(relaxed = true),
    world = world,
    zoneConfig = WorldRulesConfig(tickRate = 20),
    masterOrders = MasterOrders(mockk(relaxed = true), world, mockk(), mockk()),
  )

  init {
    connections.activateSession(ACCOUNT, masterId = MASTER_ID, masterEntityId = master)
  }

  @Test
  fun `a master disconnected mid-fight stays in the world for the protection time`() {
    world.add(master, InCombat())

    service.handleAccountDisconnected(AccountDisconnectedEvent(this, ACCOUNT))

    assertTrue(world.has(master, DisconnectProtection::class))
    assertFalse(world.has(master, PersistAndRemove::class))
  }

  @Test
  fun `a master who attacked a player and disconnects stays too, although nobody hit it back`() {
    val aggressor = ActiveStatusEffect(StatusEffectId.AGGRESSOR.id, level = 1, remainingSeconds = 100f)
    world.add(master, StatusEffects(mutableListOf(aggressor)))

    service.handleAccountDisconnected(AccountDisconnectedEvent(this, ACCOUNT))

    assertTrue(world.has(master, DisconnectProtection::class))
  }

  @Test
  fun `a master disconnected out of combat leaves at once`() {
    service.handleAccountDisconnected(AccountDisconnectedEvent(this, ACCOUNT))

    assertTrue(world.has(master, PersistAndRemove::class))
    assertFalse(world.has(master, DisconnectProtection::class))
  }

  @Test
  fun `when the play is over the driven bestia is let go and a dead one gets up again`() {
    val driven = world.createEntity { }
    val dead = world.createEntity { }
    world.add(driven, PlayerControlled)
    world.add(driven, ActivePlayer)
    world.add(dead, Dead())
    connections.registerPlayerBestiaEntity(ACCOUNT, MASTER_ID, playerBestiaId = 1L, playerBestiaEntityId = driven)
    connections.registerPlayerBestiaEntity(ACCOUNT, MASTER_ID, playerBestiaId = 2L, playerBestiaEntityId = dead)

    service.playIsOver(ACCOUNT)

    assertFalse(world.has(driven, PlayerControlled::class))
    assertFalse(world.has(driven, ActivePlayer::class))
    assertFalse(world.has(driven, Respawn::class))
    assertTrue(world.has(dead, Respawn::class))
    assertFalse(connections.hasActiveSession(ACCOUNT))
  }

  private companion object {
    const val MASTER_ID = 1L
    const val ACCOUNT = 1L
  }
}
