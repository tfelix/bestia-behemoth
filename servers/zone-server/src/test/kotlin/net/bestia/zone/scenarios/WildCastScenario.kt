package net.bestia.zone.scenarios

import java.awt.Color
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import net.bestia.protocol.CastingComponentSmsgProto.CastOutcome
import net.bestia.zone.account.AccountFactory
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.battle.damage.DamageEntitySMSG
import net.bestia.zone.battle.ecs.skill.CastingComponentSMSG
import net.bestia.zone.battle.ecs.status.FormulaDrivenVitals
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.master.MasterFactory
import net.bestia.zone.mocks.GameClientMock
import net.bestia.zone.mocks.GameClientMockFactory
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.navigation.local.LocalWalkQuery
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.skill.persistence.SkillRepository
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.MasterSpawnPointService
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/** A wild Snowcap breathes frost at a master, who sees the marked ground first and can step out of it. */
class WildCastScenario : BestiaNoSocketScenario(autoClientConnect = false) {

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

  @Autowired
  private lateinit var spawner: BestiaEntitySpawner

  @Autowired
  private lateinit var catalogue: BestiaCatalogue

  @Autowired
  private lateinit var walk: LocalWalkQuery

  private lateinit var client: GameClientMock

  private var snowcap: EntityId? = null

  @BeforeAll
  fun createMaster() {
    val account = accountFactory.createAccount(LOGIN_ACCOUNT_ID)
    val masterId = masterFactory.create(
      account.id,
      MasterFactory.CreateMasterData(
        name = "frostbitten",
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
    snowcap?.let { id -> world.modify(id) { destroy(it) } }
  }

  @Test
  @Order(1)
  fun `the master sees where the frost will land before it does`() {
    val standsAt = levelGroundNear(positionOf(master()))
    world.modify(master()) { id -> get(id, Position::class)!!.apply { x = standsAt.x; y = standsAt.y; z = standsAt.z } }
    // Loads the learnset now: the spawner reads it inside the lease, where SQL is refused.
    val species = catalogue.byIdentifier("snowcap").id
    catalogue.learnset(species)
    toughen()
    val mob = world.read { spawner.spawnMob(this, species, standsAt + Vec3L(SNOWCAP_TILES, 0, 0), persistent = false, level = 34) }
    snowcap = mob

    await { assertTrue(client.receivedAny(CastingComponentSMSG::class) { it.entityId == mob && !it.removed }) }
    val cast = assertNotNull(client.tryGetLastReceivedFor(CastingComponentSMSG::class, mob))
    assertEquals(frostBreath(), cast.skillId)
    assertEquals(2f, cast.totalSeconds)
    assertEquals(standsAt, cast.targetPosition)
    assertEquals(2, cast.area?.tiles)
    assertEquals(true, cast.area?.harmsPlayers)
    assertFalse(isStruck(), "nothing lands while the bar runs")

    await { assertTrue(isStruck()) }
    assertMasterLives()
  }

  @Test
  @Order(2)
  fun `a master who steps out of the mark is not hit`() {
    val mob = assertNotNull(snowcap)
    toughen()
    client.clearMessages()
    clearCooldowns(mob)

    await { assertTrue(client.receivedAny(CastingComponentSMSG::class) { it.entityId == mob && !it.removed }) }
    world.modify(master()) { id -> get(id, Position::class)!!.apply { y += STEP_OUT_TILES } }

    await {
      assertTrue(client.receivedAny(CastingComponentSMSG::class) { it.entityId == mob && it.outcome == CastOutcome.CAST_COMPLETED })
    }
    // The burst lasts a fifth of a second.
    Thread.sleep(500)
    assertFalse(isStruck())
    assertMasterLives()
  }

  @Test
  @Order(3)
  fun `between two casts it comes after the master and hits with its default attack`() {
    val mob = assertNotNull(snowcap)
    toughen()
    client.clearMessages()

    await {
      assertTrue(client.receivedAny(DamageEntitySMSG::class) { it.sourceEntityId == mob && it.attackId != frostBreath().toInt() })
    }
  }

  /**
   * The nearest tile with level ground to where the Snowcap appears and to where the master steps out. The master
   * starts at a random tile, and another scenario digs a hole next to the ward stone.
   */
  private fun levelGroundNear(around: Vec3L): Vec3L {
    val offsets = (-LEVEL_SEARCH_TILES..LEVEL_SEARCH_TILES)
    val tiles = offsets.flatMap { dx -> offsets.map { dy -> Vec3L(dx, dy, 0) } }
      .sortedBy { it.x * it.x + it.y * it.y }
      .map { around + it }
    var level: Vec3L? = null
    await {
      level = tiles.firstNotNullOfOrNull { tile ->
        world.read { walk.surfaceAt(tile) }?.let { tile.copy(z = it) }?.takeIf(::isLevelAround)
      }
      assertNotNull(level, "no level ground near the master")
    }

    return level!!
  }

  private fun isLevelAround(tile: Vec3L): Boolean {
    val toSnowcap = (0L..SNOWCAP_TILES).map { tile + Vec3L(it, 0, 0) }
    val toStepOut = (0L..STEP_OUT_TILES).map { tile + Vec3L(0, it, 0) }

    return listOf(toSnowcap, toStepOut).all { line ->
      line.zipWithNext().all { (from, to) -> world.read { walk.surfaceAt(to) == tile.z && walk.canStep(from, to) } }
    }
  }

  private fun isStruck(): Boolean {
    val skillId = frostBreath().toInt()

    return client.receivedAny(DamageEntitySMSG::class) { it.entityId == master() && it.attackId == skillId }
  }

  /** Enough health to live through whatever the Snowcap does, which its level's own pool would not be. */
  private fun toughen() {
    world.modify(master()) { id ->
      remove(id, FormulaDrivenVitals::class)
      get(id, Health::class)!!.apply { max = HEALTH; current = HEALTH }
    }
  }

  /** A dead master is not hit either, so without this a test about not being hit says nothing. */
  private fun assertMasterLives() {
    assertFalse(world.read { has(master(), Dead::class) }, "the master must live through this")
  }

  private fun positionOf(entityId: EntityId): Vec3L {
    return world.read { getOrThrow(entityId, Position::class).toVec3L() }
  }

  private fun frostBreath(): Long {
    return assertNotNull(skills.findByIdentifier("frost_breath")).id
  }

  private fun master(): EntityId {
    return connectionInfoService.getSelectedMasterEntityId(client.connectedPlayerId)
  }

  private companion object {
    const val LOGIN_ACCOUNT_ID = 71L
    const val HEALTH = 100_000
    const val SNOWCAP_TILES = 2L
    const val STEP_OUT_TILES = 4L
    const val LEVEL_SEARCH_TILES = 12
  }
}
