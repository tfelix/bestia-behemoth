package net.bestia.zone.boot

import net.bestia.zone.battle.ProtectedZones
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.cartography.marker.WardFieldMarkers
import net.bestia.zone.cartography.poi.MapPoiIndex
import net.bestia.zone.cluster.CellLoadStage
import net.bestia.zone.cluster.CellLoader
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.script.ecs.ScriptComponent
import net.bestia.zone.script.persistence.ScriptEntityPersister
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component

/**
 * A ward stone is saved as a bare script entity. Its look, its aura, its protected zone and its map marker are
 * given to it once it is in the world. They go by themselves when the stone leaves.
 */
@Component
class WardStoneCellLoad(
  private val statusEffectService: StatusEffectService,
  private val protectedZones: ProtectedZones,
  private val mapPois: MapPoiIndex,
  private val wardFields: WardFieldMarkers,
  private val worldService: WorldService,
  private val ownedCells: OwnedCells,
) : CellLoader {

  override val stage = CellLoadStage.AFTER_ENTITIES

  override fun read(cells: CellSet): Rehydration {
    return Rehydration { world ->
      stonesIn(world, cells).forEach { (stone, at) -> raise(world, stone, at) }
    }
  }

  private fun stonesIn(world: World, cells: CellSet): List<Pair<EntityId, Vec3L>> {
    val stones = ArrayList<Pair<EntityId, Vec3L>>()
    world.each(ScriptComponent::class) { id, script ->
      if (script.scriptId != ScriptEntityPersister.SPAWN_POINT_SCRIPT_ID) return@each
      val at = world.get(id, Position::class)?.toVec3L() ?: return@each
      if (ownedCells.owns(at, cells)) stones.add(id to at)
    }

    return stones
  }

  private fun raise(world: World, stone: EntityId, at: Vec3L) {
    world.add(stone, EntityVisual(VisualKind.STRUCTURE, StaticEntityKind.WARD_STONE.ordinal.toLong()))
    statusEffectService.applyEffect(world, stone, StatusEffectId.WARD_AURA, level = 1)
    protectedZones.onStoneRaised(stone, at)

    val metres = worldService.config.voxelSize
    mapPois.onWardStoneRaised(stone, at.x * metres, at.y * metres)
    wardFields.onStoneRaised(stone, at.x * metres, at.y * metres)
  }
}
