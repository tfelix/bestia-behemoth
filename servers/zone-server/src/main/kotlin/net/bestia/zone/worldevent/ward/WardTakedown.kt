package net.bestia.zone.worldevent.ward

import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.WorldObjectResidencyService
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.mana.ManaField
import net.bestia.zone.world.mana.ManaGround
import net.bestia.zone.worldevent.persistence.StoredWard
import net.bestia.zone.worldevent.rift.RiftField
import org.springframework.stereotype.Component

/**
 * Takes a ward pillar down and lets its charge go back over the land it drew from: when it breaks full, when Unbind
 * breaks it, and when its master raises another. Tick thread.
 */
@Component
class WardTakedown(
  private val wards: Wards,
  private val residency: WorldObjectResidencyService,
  private val field: ManaField,
  private val ground: ManaGround,
  private val config: WardConfig,
  private val worldService: WorldService,
) {

  fun takeDown(world: World, ward: StoredWard) {
    val at = Vec3L(ward.x, ward.y, ward.z)
    val size = worldService.config.chunkSize.toLong()
    residency.entitiesIn(Math.floorDiv(at.x, size).toInt(), Math.floorDiv(at.y, size).toInt())
      .firstOrNull {
        world.get(it, StaticVisual::class)?.kind == StaticEntityKind.WARD_PILLAR &&
          world.get(it, Position::class)?.toVec3L() == at
      }
      ?.let { residency.remove(world, it) }
    wards.remove(ward)

    val voxel = worldService.config.voxelSize
    // Every change to the mana field happens under its lock, see RiftSystem.
    synchronized(field) {
      RiftField(field, ground).spill(ward.x * voxel, ward.y * voxel, config.radiusMetres, ward.chargeMotes)
    }
  }
}
