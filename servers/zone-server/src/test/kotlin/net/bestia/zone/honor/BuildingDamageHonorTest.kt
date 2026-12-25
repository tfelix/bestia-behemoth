package net.bestia.zone.honor

import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.InCombat
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.honor.ecs.Honor
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.identity.ecs.OrderNpc
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import kotlin.test.Test
import kotlin.test.assertEquals

class BuildingDamageHonorTest {

  private var warZoneCoversAll = false
  private val warZones = object : WarZoneMap {
    override fun covers(at: Vec3L): Boolean {
      return warZoneCoversAll
    }

    override fun rivalKill(at: Vec3L) {}
  }

  private val fixture = HonorFixture { f -> listOf(BuildingDamageHonorSystem(f.service, f.masters, FactionRivalry(), warZones)) }
  private val world = fixture.world

  private val vandal = fixture.master(HERE)

  init {
    // Somebody to see it.
    fixture.master(HERE + Vec3L(10, 0, 0))
  }

  @Test
  fun `a scratch on a house costs nothing`() {
    val house = building(StaticEntityKind.BUILDING_RESIDENCE)

    damage(house, 10)

    assertEquals(20, globalOf(vandal))
  }

  @Test
  fun `more than a tenth of a house costs honor once however long it goes on`() {
    val house = building(StaticEntityKind.BUILDING_RESIDENCE)

    damage(house, 11)
    damage(house, 40)

    assertEquals(18, globalOf(vandal))
  }

  @Test
  fun `a tree is not a building`() {
    val tree = building(StaticEntityKind.entries.first { !it.isBuilding })

    damage(tree, 50)

    assertEquals(20, globalOf(vandal))
  }

  @Test
  fun `a station somebody built counts as a building`() {
    val station = world.createEntity { id ->
      add(id, Health(100, 100))
      add(id, PlayerStructureIdentity(structureId = 1L, ownerAccountId = 999L, ownerMasterId = 1L))
    }

    damage(station, 20)

    assertEquals(18, globalOf(vandal))
  }

  @Test
  fun `a rival Order breaks a temple inside a war zone for free`() {
    swear(vandal, Faction.CHAOS)
    warZoneCoversAll = true

    damage(temple(Faction.ETERNITY), 20)

    assertEquals(20, globalOf(vandal))
  }

  @Test
  fun `what a rival broke in a war zone is not charged long after it`() {
    swear(vandal, Faction.CHAOS)
    warZoneCoversAll = true
    val temple = temple(Faction.ETERNITY)
    damage(temple, 20)

    world.remove(temple, InCombat::class)
    warZoneCoversAll = false
    world.tick(0.1f)

    assertEquals(20, globalOf(vandal))
  }

  @Test
  fun `outside a war zone even a rival pays for a temple`() {
    swear(vandal, Faction.CHAOS)

    damage(temple(Faction.ETERNITY), 20)

    assertEquals(18, globalOf(vandal))
  }

  @Test
  fun `an unsworn master or a non-opposing Order pays inside a war zone too`() {
    warZoneCoversAll = true
    damage(temple(Faction.ETERNITY), 20)
    assertEquals(18, globalOf(vandal))

    swear(vandal, Faction.CIRCLE)
    damage(temple(Faction.CHAOS), 20)
    assertEquals(16, globalOf(vandal))
  }

  @Test
  fun `a temple site under construction follows the temple's rule`() {
    swear(vandal, Faction.CHAOS)
    warZoneCoversAll = true
    val site = world.createEntity { id ->
      add(id, Health(100, 100))
      add(id, Position.fromVec3(HERE))
      add(id, PlayerStructureIdentity(structureId = 2L, ownerAccountId = 999L, ownerMasterId = 1L))
      add(id, FactionOwned(Faction.ETERNITY))
    }

    damage(site, 20)

    assertEquals(20, globalOf(vandal))
  }

  @Test
  fun `a temple's priest is no building`() {
    val priest = temple(Faction.ETERNITY)
    world.add(priest, OrderNpc)

    damage(priest, 20)

    assertEquals(20, globalOf(vandal))
  }

  private fun temple(order: Faction): EntityId {
    return world.createEntity { id ->
      add(id, Health(100, 100))
      add(id, Position.fromVec3(HERE))
      add(id, FactionOwned(order))
    }
  }

  private fun swear(master: EntityId, order: Faction) {
    world.add(master, FactionMembership(faction = order))
  }

  private fun building(kind: StaticEntityKind): EntityId {
    return world.createEntity { id ->
      add(id, Health(100, 100))
      add(id, StaticVisual(kind, variant = 0, heightDm = 50))
    }
  }

  private fun damage(target: EntityId, amount: Int) {
    val taken = world.get(target, TakenDamage::class) ?: world.add(target, TakenDamage())
    taken.addDamage(vandal, amount)
    world.add(target, InCombat())
    world.tick(0.1f)
  }

  private fun globalOf(entity: EntityId): Int {
    return world.get(entity, Honor::class)!!.shownValue
  }

  private companion object {
    val HERE = Vec3L(10_000, 10_000, 0)
  }
}
