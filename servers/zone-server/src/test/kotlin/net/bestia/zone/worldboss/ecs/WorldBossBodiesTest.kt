package net.bestia.zone.worldboss.ecs

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.InCombat
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.spawn.ecs.DenMember
import net.bestia.zone.spawn.ecs.SpawnerSystem
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.anchor.SimulationAnchor
import net.bestia.zone.worldboss.WorldBossConfig
import net.bestia.zone.worldboss.WorldBossFixture
import net.bestia.zone.worldboss.WorldBossFixture.Companion.HOUR
import net.bestia.zone.worldboss.WorldBossFixture.Companion.LAIR
import net.bestia.zone.worldboss.WorldBossFixture.Companion.PATROL_SPOT
import net.bestia.zone.worldboss.agenda.BossActivity
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorldBossBodiesTest {

  private val fixture = WorldBossFixture()
  private val mobs = mockk<BestiaEntitySpawner> {
    every { spawnMob(any(), any<Long>(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } answers {
      body(at = thirdArg(), den = arg(4))
    }
  }
  private var isOwnGround = true
  private val system = WorldBossBodies(
    fixture.bosses, WorldBossSpawner(mobs, fixture.bestias, fixture.lairs), WorldBossConduct(fixture.territory),
    fixture.territory, { isOwnGround }, fixture.worldService, fixture.clock, WorldBossConfig(),
  )
  private val world = testWorld(systems = listOf(system))
  private val attacker = world.createEntity { id -> add(id, Account(9)) }

  init {
    fixture.liveUntil(5.0)
  }

  private fun body(at: Vec3L, den: DenMember?): EntityId {
    return world.createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, Health(1_000, 1_000))
      add(id, AiAgent("boss", "boss", goals = emptyList(), actionResolver = mockk(), memory = Blackboard()))
      den?.let { add(id, it) }
    }
  }

  /** [seconds] of real time, in which the planner runs too. */
  private fun live(seconds: Int) {
    repeat(seconds * 2) { half ->
      world.tick(0.5f)
      if (half % 2 == 1) fixture.now += 3
      if (half % 20 == 19) fixture.planner.runAt(fixture.now)
    }
  }

  private fun playerAt(x: Long): EntityId {
    return world.createEntity { id ->
      add(id, Position(x, 0, 0))
      add(id, SimulationAnchor())
    }
  }

  private fun bodies(): List<EntityId> {
    return world.query(WorldBossBody::class).map { it }
  }

  private fun healthOf(body: EntityId): Int {
    return world.getOrThrow(body, Health::class).current
  }

  private fun memoryOf(body: EntityId): Blackboard {
    return world.getOrThrow(body, AiAgent::class).memory
  }

  /** What a hit of a player leaves behind. `InCombat` runs out on its own only where its system runs. */
  private fun hit(body: EntityId, healthAfter: Int) {
    world.getOrThrow(body, Health::class).current = healthAfter
    (world.get(body, TakenDamage::class) ?: world.add(body, TakenDamage())).addDamage(attacker, 10)
    world.add(body, InCombat())
  }

  @Test
  fun `it has a body only while somebody is near`() {
    live(2)
    assertTrue(bodies().isEmpty())

    val player = playerAt(200)
    live(2)
    assertNotNull(world.get(bodies().single(), DenMember::class))

    world.destroy(player)
    live(SpawnerSystem.UNLOAD_DELAY_SECONDS.toInt() - 10)
    assertEquals(1, bodies().size, "somebody who comes back at once finds it where it was")

    live(20)
    assertTrue(bodies().isEmpty())
  }

  @Test
  fun `it comes back as hurt as it was left`() {
    fixture.liveUntil(11.0)
    val player = playerAt(PATROL_SPOT.x)
    live(1)
    world.getOrThrow(bodies().single(), Health::class).current = 437

    world.destroy(player)
    live(70)
    assertTrue(bodies().isEmpty())

    playerAt(PATROL_SPOT.x)
    live(1)
    assertEquals(437, healthOf(bodies().single()))
  }

  @Test
  fun `its wounds close while it rests in its lair, and not while it is fought there`() {
    playerAt(10)
    live(1)
    val boss = bodies().single()
    hit(boss, healthAfter = 500)
    live(60)
    assertEquals(500, healthOf(boss))

    world.remove(boss, InCombat::class)
    live(600)

    val healed = healthOf(boss)
    assertTrue(healed in 505..530, "ten real minutes are two in a hundred: $healed")
  }

  @Test
  fun `a fight keeps the body and stops the agenda, however far the players are`() {
    val player = playerAt(100)
    live(1)
    val boss = bodies().single()
    hit(boss, healthAfter = 900)
    world.destroy(player)

    // Three real minutes, in which its patrol would have begun.
    fixture.now = 6 * HOUR - 60
    live(180)

    assertEquals(listOf(boss), bodies())
    assertEquals(BossActivity.REST, fixture.state().activity)
    assertEquals(0.9, fixture.state().healthAt(fixture.now), 0.001)

    world.remove(boss, InCombat::class)
    live(150)
    assertTrue(bodies().isEmpty())
    assertEquals(BossActivity.PATROL, fixture.state().activity)
  }

  @Test
  fun `one that breaks off a fight goes home at once`() {
    fixture.liveUntil(11.0)
    playerAt(PATROL_SPOT.x)
    live(1)
    val boss = bodies().single()
    hit(boss, healthAfter = 800)
    live(1)
    assertNotNull(fixture.state().heldSince)

    memoryOf(boss).set(BestiaDomain.BREAKING_OFF, true)
    live(1)

    assertNull(fixture.state().heldSince)
    assertEquals(BossActivity.RETURN, fixture.state().activity)
    assertEquals(0.8, fixture.state().health)
  }

  @Test
  fun `its body follows the agenda, hunts when it is time to and lies down to rest`() {
    playerAt(10)
    live(1)
    val boss = bodies().single()
    assertEquals(100, memoryOf(boss).get(BestiaDomain.TIREDNESS))
    assertEquals(Vec3L(0, 0, 0), memoryOf(boss).get(BestiaDomain.HOME_POSITION))

    fixture.liveUntil(13.0)
    playerAt(0).also { world.getOrThrow(it, Position::class).y = 300 }
    // The body left at the lair goes first.
    live(2)
    val hunting = bodies().single()
    assertEquals(true, memoryOf(hunting).get(BestiaDomain.HUNTS_PREY))
    assertEquals(0, memoryOf(hunting).get(BestiaDomain.TIREDNESS))
    assertEquals(Vec3L(0, 300, 0), memoryOf(hunting).get(BestiaDomain.HOME_POSITION))
  }

  @Test
  fun `there is one body only, on the node whose ground it stands on`() {
    playerAt(10)
    isOwnGround = false
    live(1)
    assertTrue(bodies().isEmpty())

    isOwnGround = true
    world.createEntity { id ->
      add(id, WorldBossBody(LAIR))
      add(id, Ghost(ownerNodeId = 2))
    }
    live(1)
    assertEquals(0, bodies().count { !world.isGhost(it) })
  }

  @Test
  fun `the body of a defeated boss, or of one nobody knows, goes`() {
    playerAt(10)
    live(1)
    val stranger = body(Vec3L(0, 0, 0), den = null).also { world.add(it, WorldBossBody(12345)) }
    fixture.bosses.change(LAIR) { it.defeated(by = 9, Instant.EPOCH) }

    live(1)

    assertTrue(bodies().isEmpty())
    assertTrue(!world.isAlive(stranger))
  }
}
