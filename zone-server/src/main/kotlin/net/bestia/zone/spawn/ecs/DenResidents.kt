package net.bestia.zone.spawn.ecs

import net.bestia.zone.cluster.CellResidents
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * The dens of a place. Their packs need nothing here: a creature has a `Position` and leaves with the other
 * entities, unsaved, and the den that is raised again stocks a new pack.
 */
@Component
class DenResidents(
  private val cellIndex: SpawnerCellIndex,
) : CellResidents {

  override fun takeOut(world: World, isLeaving: (Vec3L) -> Boolean): List<EntityId> {
    val leaving = ArrayList<Pair<EntityId, Vec3L>>()
    world.each(Spawner::class) { id, den -> if (isLeaving(den.position)) leaving.add(id to den.position) }
    leaving.forEach { (id, at) -> cellIndex.remove(id, at) }

    return leaving.map { (id, _) -> id }
  }
}
