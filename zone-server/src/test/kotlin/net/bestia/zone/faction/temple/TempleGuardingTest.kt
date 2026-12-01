package net.bestia.zone.faction.temple

import io.mockk.mockk
import net.bestia.worldgen.core.Faction
import net.bestia.zone.ai.perception.Hostility
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.honor.FactionRivalry
import net.bestia.zone.honor.WarZoneMap
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OrderNpc
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TempleGuardingTest {

  private val world = testWorld()
  private var warZoneCoversAll = false
  private val warZones = object : WarZoneMap {
    override fun covers(at: Vec3L): Boolean {
      return warZoneCoversAll
    }

    override fun rivalKill(at: Vec3L) {}
  }
  private val temples = TempleRegistry(mockk(relaxed = true), mockk<AsyncJobExecutor>(relaxed = true))
  private val guarding = TempleGuarding(temples, warZones, FactionRivalry(), FactionConfig())

  private val guard = world.createEntity { id ->
    add(id, Position.fromVec3(TEMPLE_AT))
    add(id, FactionOwned(Faction.ETERNITY))
    add(id, OrderNpc)
  }

  init {
    temples.put(Temple(40L, Faction.ETERNITY, 4, TEMPLE_AT, 5L, Instant.EPOCH, Instant.EPOCH, standing = true))
  }

  @Test
  fun `a guard leaves a passer-by alone, even one of an opposing Order outside a war zone`() {
    assertFalse(isFoe(master(null)))
    assertFalse(isFoe(master(Faction.CHAOS)))
  }

  @Test
  fun `a guard attacks an opposing member inside an open war zone, but never its own`() {
    warZoneCoversAll = true

    assertTrue(isFoe(master(Faction.CHAOS)))
    assertFalse(isFoe(master(Faction.ETERNITY)))
    assertFalse(isFoe(master(null)))
  }

  @Test
  fun `a guard attacks whoever harmed the temple's people or a member near it`() {
    val priestKiller = master(null)
    val priest = world.createEntity { id -> add(id, FactionOwned(Faction.ETERNITY)) }
    world.add(priest, TakenDamage().also { it.addDamage(priestKiller, 10) })

    val bully = master(Faction.ETERNITY)
    val victim = master(Faction.ETERNITY)
    world.add(victim, TakenDamage().also { it.addDamage(bully, 10) })

    assertTrue(isFoe(priestKiller))
    assertTrue(isFoe(bully))
  }

  @Test
  fun `a member far from the temple is not the guard's to avenge`() {
    val attacker = master(null)
    val farAway = master(Faction.ETERNITY, at = TEMPLE_AT + Vec3L(500, 0, 0))
    world.add(farAway, TakenDamage().also { it.addDamage(attacker, 10) })

    assertFalse(isFoe(attacker))
  }

  private fun isFoe(candidate: EntityId): Boolean {
    return Hostility.isIntruder(world, guard, candidate, guarding)
  }

  private fun master(faction: Faction?, at: Vec3L = TEMPLE_AT + Vec3L(3, 0, 0)): EntityId {
    return world.createEntity { id ->
      add(id, Master(masterId = id, name = "Ash"))
      add(id, Position.fromVec3(at))
      add(id, FactionMembership(faction))
    }
  }

  private companion object {
    val TEMPLE_AT = Vec3L(100, 200, 30)
  }
}
