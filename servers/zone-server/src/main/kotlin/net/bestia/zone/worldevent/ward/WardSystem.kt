package net.bestia.zone.worldevent.ward

import net.bestia.zone.cluster.field.OwnGround
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.mana.ManaField
import net.bestia.zone.world.mana.ManaGround
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldevent.persistence.StoredWard
import net.bestia.zone.worldevent.rift.RiftField
import org.springframework.stereotype.Component

/**
 * Once a minute every ward pillar draws the land around it into its charge, until it is full. A ward left full
 * for [WardConfig.fullBestiaDays] breaks and spills. Touches no component in the step; taking a pillar down goes in a
 * deferred block.
 */
@Component
class WardSystem(
  private val wards: Wards,
  private val takedown: WardTakedown,
  private val field: ManaField,
  manaGround: ManaGround,
  private val config: WardConfig,
  private val clock: BestiaClock,
  private val worldService: WorldService,
  private val ownGround: OwnGround? = null,
) : System {

  private val riftField = RiftField(field, manaGround)

  override val phase = Phase.UPKEEP

  override val schedule: Schedule = Schedule.EverySeconds(60f)

  override val reads: ComponentClassSet = emptySet()

  override val writes: ComponentClassSet = emptySet()

  override fun update(world: World, deltaTime: Float) {
    // A ward draws once: on the node that owns its ground.
    val voxel = worldService.config.voxelSize
    val all = wards.all().filter { ownGround?.has(it.x * voxel, it.y * voxel) != false }
    if (all.isEmpty()) return

    val now = clock.now().absoluteSecond
    val drawing = all.filterNot { it.isFull }
    synchronized(field) { drawing.forEach { draw(it, now, deltaTime.toDouble()) } }

    val breaking = all.filter { it.isFull && now - it.fullSinceSecond >= config.fullBestiaDays * BESTIA_DAY_SECONDS }
    world.defer {
      breaking.forEach { takedown.takeDown(world, it) }
      wards.saveAll(drawing)
    }
  }

  private fun draw(ward: StoredWard, now: Long, seconds: Double) {
    val voxel = worldService.config.voxelSize
    val x = ward.x * voxel
    val y = ward.y * voxel
    val taken = riftField.pull(x, y, config.radiusMetres, config.pullPerMinute * seconds / 60.0, config.floorDensity)

    val room = ward.capacityMotes - ward.chargeMotes
    if (taken < room) {
      ward.chargeMotes += taken
      return
    }
    // What a full ward cannot hold stays where it was drawn from.
    riftField.spill(x, y, config.radiusMetres, taken - room)
    ward.chargeMotes = ward.capacityMotes
    ward.fullSinceSecond = now
  }

  private companion object {
    const val BESTIA_DAY_SECONDS = 86_400.0
  }
}
