package net.bestia.zone.artificer.harvester

import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.prop.StationSpill
import net.bestia.zone.prop.StructureEntry
import org.springframework.stereotype.Component

/** A Mana Harvester knocked down shatters what it held: the crystals' mana goes back into the land where it stood. */
@Component
class HarvesterSpill(
  private val harvesters: Harvesters,
  private val work: HarvesterWork,
) : StationSpill {

  override fun spill(world: World, station: StructureEntry, at: Vec3L) {
    if (station.kind != StaticEntityKind.MANA_HARVESTER) return

    work.shatter(harvesters.of(station.id), at)
  }
}
