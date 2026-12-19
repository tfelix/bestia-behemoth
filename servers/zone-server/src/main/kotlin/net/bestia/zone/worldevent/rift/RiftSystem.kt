package net.bestia.zone.worldevent.rift

import net.bestia.zone.cluster.field.OwnGround
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.omen.OmenRaiser
import net.bestia.zone.townsfolk.rumour.RumourKind
import net.bestia.zone.townsfolk.rumour.RumourService
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.mana.ManaField
import net.bestia.zone.world.mana.ManaGround
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.rift.RiftLifecycle.News
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component

/**
 * Moves every rift on once a minute, keeps a gate standing at each open one and lets its hordes out. Touches no component in the
 * step; gates and rumours go in a deferred block, because other systems touch those beside this one.
 */
@Component
class RiftSystem(
  private val rifts: Rifts,
  private val field: ManaField,
  manaGround: ManaGround,
  config: RiftConfig,
  private val clock: BestiaClock,
  private val worldService: WorldService,
  private val rumours: RumourService,
  private val hordes: RiftHordes,
  private val seals: RiftSeals,
  private val statusEffects: StatusEffectService,
  private val omens: OmenRaiser,
  private val crystals: RiftCrystals,
  private val tempers: RiftTempers,
  private val seeds: RiftSeeds,
  private val ground: RiftGround,
  private val events: ApplicationEventPublisher,
  private val ownGround: OwnGround? = null,
) : System {

  private val lifecycle = RiftLifecycle(config, RiftField(field, manaGround), realSecondsPerBestiaSecond = 1.0 / clock.speedFactor)

  /** Gate entities by rift. Not persisted: a gate is put up again after a restart. */
  private val gates = HashMap<Long, EntityId>()

  /** The rifts of the last run. */
  private var tended: Set<Long> = emptySet()

  override val phase = Phase.UPKEEP

  override val schedule: Schedule = Schedule.EverySeconds(60f)

  override val reads: ComponentClassSet = emptySet()

  override val writes: ComponentClassSet = emptySet()

  override fun update(world: World, deltaTime: Float) {
    // A rift runs on the node that owns its ground: its gate stands there and its hordes pour out there.
    val active = rifts.active().filter { ownGround?.has(it.x, it.y) != false }
    if (active.isEmpty() && gates.isEmpty() && tended.isEmpty()) return

    val now = clock.now().absoluteSecond
    val news = synchronized(field) {
      val heard = active.mapNotNull { rift -> lifecycle.step(rift, now, deltaTime.toDouble())?.let { rift to it } }
      lifecycle.merge(active)
      heard
    }

    world.defer {
      // Ended by another node, such as the directing node calling its event off: its creatures go too.
      val ids = active.mapTo(HashSet()) { it.id }
      (tended - ids).forEach {
        hordes.forget(world, it)
        crystals.forget(it)
      }
      tended = ids
      keepGates(world, active, now)
      active.forEach { rift -> gates[rift.id]?.let { tempers.tend(world, rift, it, now) } }
      active.filter { it.phase == StoredRift.Phase.KNOT }.forEach { seeds.tend(it, now) }
      val sealed = active.filter { rift -> gates[rift.id]?.let { seals.tend(world, rift, it, now) } == true }
      hordes.tend(world, active, now)
      crystals.tend(world, active, now)
      keepGates(world, active, now)
      rifts.saveAll(active)
      news.filter { (_, what) -> what == News.COLLAPSED }.forEach { (rift, _) ->
        omens.raiseAt(world, rift.x, rift.y)
        events.publishEvent(RiftCollapsedEvent(rift.id, rift.provinceIndex, rift.kindles))
      }
      news.forEach { (rift, what) -> tell(rift, what) }
      sealed.forEach { tell(it, News.SEALED) }
    }
  }

  private fun keepGates(world: World, rifts: List<StoredRift>, now: Long) {
    val open = rifts.filter { it.phase == StoredRift.Phase.OPEN }.associateBy { it.id }

    gates.entries.removeIf { (riftId, gate) ->
      val gone = riftId !in open || !world.isAlive(gate)
      if (gone && world.isAlive(gate)) world.destroy(gate)
      gone
    }

    val gateless = open.values.filter { it.id !in gates }
    if (gateless.isEmpty()) return

    // One gate per rift: one standing already, such as a scenario put up by hand, is the one tended, not a second.
    val standing = HashMap<Long, EntityId>()
    world.query(RiftGate::class).each { id -> standing[get<RiftGate>().riftId] = id }

    gateless.forEach { rift ->
      standing[rift.id]?.let { gate ->
        gates[rift.id] = gate
        return@forEach
      }
      val at = ground.at(rift.x, rift.y) ?: return@forEach
      gates[rift.id] = world.createEntity { id ->
        add(id, Position.fromVec3(at))
        add(id, EntityVisual(VisualKind.STRUCTURE, StaticEntityKind.RIFT_GATE.ordinal.toLong()))
        add(id, RiftGate(rift.id))
        // A target a Dispel can aim at, which nothing can break: only its seal window can be lifted.
        add(id, CombatStats(CombatValues.ofStructure(GATE_DEFENSE)))
        add(id, Health(GATE_HEALTH, GATE_HEALTH))
        statusEffects.applyEffect(this, id, StatusEffectId.INVULNERABLE, level = 1)
        tempers.dress(this, rift, id, now)
      }
    }
  }

  private fun tell(rift: StoredRift, what: News) {
    val kind = when (what) {
      News.OPENED -> RumourKind.RIFT_OPENED
      News.COLLAPSED -> RumourKind.RIFT_COLLAPSED
      News.SEALED -> RumourKind.RIFT_SEALED
      News.DISSOLVED -> return
    }
    val voxel = worldService.config.voxelSize
    rumours.post(kind, (rift.x / voxel).toLong(), (rift.y / voxel).toLong(), strength = 0.9)
  }

  private companion object {
    const val GATE_DEFENSE = 100
    const val GATE_HEALTH = 1_000_000
  }
}
