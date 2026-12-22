package net.bestia.zone.scenarios

import java.awt.Color
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import net.bestia.protocol.CastingComponentSmsgProto.CastOutcome
import net.bestia.zone.account.AccountFactory
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.battle.ecs.skill.Casting
import net.bestia.zone.battle.ecs.skill.CastingComponentSMSG
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.casting.net.ActivateSkillCMSG
import net.bestia.zone.control.net.MoveEntityCMSG
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.master.MasterFactory
import net.bestia.zone.mocks.GameClientMock
import net.bestia.zone.mocks.GameClientMockFactory
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.skill.persistence.SkillRepository
import net.bestia.zone.travel.Journey
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.MasterSpawnPointService
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/** A master starts a cast while walking: it stops, stands for as long as the bar runs, and walks again after it. */
class CastHoldScenario : BestiaNoSocketScenario(autoClientConnect = false) {

  @Autowired
  private lateinit var accountFactory: AccountFactory

  @Autowired
  private lateinit var masterFactory: MasterFactory

  @Autowired
  private lateinit var masterSpawnPointService: MasterSpawnPointService

  @Autowired
  private lateinit var gameClientFactory: GameClientMockFactory

  @Autowired
  private lateinit var connectionInfoService: ConnectionInfoService

  @Autowired
  private lateinit var world: WorldView

  @Autowired
  private lateinit var skills: SkillRepository

  private lateinit var client: GameClientMock

  @BeforeAll
  fun createMaster() {
    val account = accountFactory.createAccount(LOGIN_ACCOUNT_ID)
    val masterId = masterFactory.create(
      account.id,
      MasterFactory.CreateMasterData(
        name = "standstill",
        hairColor = Color.WHITE,
        skinColor = Color.WHITE,
        hair = Hairstyle.HAIR_1,
        face = Face.FACE_1,
        body = BodyType.BODY_M_1,
        spawnPointId = masterSpawnPointService.ensureComputed().first().id.toInt(),
        slot = 0,
      )
    ).id

    client = gameClientFactory.getGameClient(accountId = account.id)
    client.connect(masterId)
    holdTerrain(client)
  }

  /** Every Spring context shares one world and one H2 database, see `PlayerBestiaRespawnScenario`. */
  @AfterAll
  fun leaveNothingBehind() {
    client.disconnect()
  }

  @Test
  @Order(1)
  fun `a cast started on the way stops the master, and no click moves it until the bar is full`() {
    // Looked up first: SQL is refused inside the lease.
    val skillId = assertNotNull(skills.findByIdentifier("M_MAGIC_SENSE")).id
    world.modify(master()) { id ->
      get(id, KnownSkills::class)!!.learnOrUpdate(skillId, 1)
      get(id, Mana::class)!!.apply { max = 100; current = 100 }
    }
    val start = position()
    walkTo(start + Vec3L(20, 0, 0))
    await { assertNotEquals(start, position()) }

    client.sendMessage(ActivateSkillCMSG(client.connectedPlayerId, skillId, 1, Vec3L.ZERO, targetEntityId = 0L))
    await { assertTrue(isCasting() && !isWalking()) }
    val standsAt = position()

    walkTo(standsAt + Vec3L(0, 20, 0))
    await {
      assertTrue(client.receivedAny(CastingComponentSMSG::class) { it.entityId == master() && it.outcome == CastOutcome.CAST_COMPLETED })
      assertFalse(isCasting())
    }
    assertEquals(standsAt, position())
  }

  @Test
  @Order(2)
  fun `it walks again after the cast`() {
    val standsAt = position()

    walkTo(standsAt + Vec3L(20, 0, 0))

    await { assertNotEquals(standsAt, position()) }
  }

  private fun walkTo(destination: Vec3L) {
    client.sendMessage(MoveEntityCMSG(client.connectedPlayerId, master(), waypoints = listOf(destination)))
  }

  private fun isCasting(): Boolean {
    return world.read { has(master(), Casting::class) }
  }

  private fun isWalking(): Boolean {
    return world.read { has(master(), Path::class) || has(master(), Journey::class) }
  }

  private fun position(): Vec3L {
    return world.read { getOrThrow(master(), Position::class).toVec3L() }
  }

  private fun master(): EntityId {
    return connectionInfoService.getSelectedMasterEntityId(client.connectedPlayerId)
  }

  private companion object {
    const val LOGIN_ACCOUNT_ID = 72L
  }
}
