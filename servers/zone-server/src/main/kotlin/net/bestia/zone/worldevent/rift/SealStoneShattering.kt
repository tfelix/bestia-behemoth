package net.bestia.zone.worldevent.rift

import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.WorldObjectResidencyService
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.mana.ManaConcentrationService
import net.bestia.zone.worldevent.persistence.StoredSealStone
import org.springframework.stereotype.Component

/** A seal stone that breaks spills the mana its rift gathered over the ground a collapse would have hit. */
@Component
class SealStoneShattering(
  private val residency: WorldObjectResidencyService,
  private val stones: SealStones,
  private val mana: ManaConcentrationService,
  private val worldService: WorldService,
) {

  fun shatter(world: World, stone: StoredSealStone) {
    val at = Vec3L(stone.x, stone.y, stone.z)
    val size = worldService.config.chunkSize.toLong()
    residency.entitiesIn(Math.floorDiv(at.x, size).toInt(), Math.floorDiv(at.y, size).toInt())
      .firstOrNull {
        world.get(it, StaticVisual::class)?.kind == StaticEntityKind.SEAL_STONE &&
          world.get(it, Position::class)?.toVec3L() == at
      }
      ?.let { residency.remove(world, it) }
    stones.remove(stone)
    mana.release(at, stone.motes, SPILL_RADIUS_METRES)
  }

  private companion object {
    /** As a rift that collapses, over the same ground. */
    const val SPILL_RADIUS_METRES = 300.0
  }
}
