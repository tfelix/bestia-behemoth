package net.bestia.zone.honor

import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.honor.ecs.Honor
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.identity.ecs.OrderNpc
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OrderNpcKillReporterTest {

  private var warZoneCoversAll = false
  private val warZones = object : WarZoneMap {
    override fun covers(at: Vec3L): Boolean {
      return warZoneCoversAll
    }

    override fun rivalKill(at: Vec3L) {}
  }

  private val fixture = HonorFixture { f -> listOf(OrderNpcKillReporter(f.service, f.masters, FactionRivalry(), warZones)) }
  private val world = fixture.world

  private val killer = fixture.master(HERE)
  private val honorBefore = globalOf(killer)

  init {
    // Somebody to see it.
    fixture.master(HERE + Vec3L(10, 0, 0))
  }

  @Test
  fun `killing a temple's priest is a crime like killing a townsperson`() {
    kill(priestOf(Faction.ETERNITY))

    assertTrue(globalOf(killer) < honorBefore)
  }

  @Test
  fun `an opposing member kills it inside a war zone for free`() {
    world.add(killer, FactionMembership(faction = Faction.CHAOS))
    warZoneCoversAll = true

    kill(priestOf(Faction.ETERNITY))

    assertEquals(honorBefore, globalOf(killer))
  }

  @Test
  fun `outside a war zone, or for a non-opposing Order, it is a crime again`() {
    world.add(killer, FactionMembership(faction = Faction.CHAOS))
    kill(priestOf(Faction.ETERNITY))
    val afterOutside = globalOf(killer)
    assertTrue(afterOutside < honorBefore)

    warZoneCoversAll = true
    world.add(killer, FactionMembership(faction = Faction.CIRCLE))
    kill(priestOf(Faction.ETERNITY))
    assertTrue(globalOf(killer) < afterOutside)
  }

  private fun priestOf(order: Faction): EntityId {
    return world.createEntity { id ->
      add(id, Position.fromVec3(HERE + Vec3L(2, 0, 0)))
      add(id, FactionOwned(order))
      add(id, OrderNpc)
    }
  }

  private fun kill(victim: EntityId) {
    world.add(victim, TakenDamage().also { it.addDamage(killer, 20) })
    world.add(victim, Dead())
    world.tick(0.1f)
    world.destroy(victim)
  }

  private fun globalOf(entity: EntityId): Int {
    return world.get(entity, Honor::class)!!.shownValue
  }

  private companion object {
    val HERE = Vec3L(10_000, 10_000, 0)
  }
}
