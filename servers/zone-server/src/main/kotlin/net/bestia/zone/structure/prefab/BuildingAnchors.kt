package net.bestia.zone.structure.prefab

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSite
import net.bestia.zone.world.stream.ChunkCoords
import org.springframework.stereotype.Service

/** The spots inside a town building, its beds and counters, as places to stand in the world. */
@Service
class BuildingAnchors(
  private val prefabs: BuildingPrefabCatalogue,
  private val worldService: WorldService,
) {

  /**
   * Where [building]'s anchors of [kind] are, in the prefab's file order. Empty for a building with no prefab, or a
   * prefab with no such spot. On the ground floor an anchor stands where the doorstep does, at the floor the town
   * graded; on an upper floor that many storeys higher.
   */
  fun anchorsOf(building: SettlementSite.Building, kind: AnchorKind): List<Vec3L> {
    val placed = building.prefab ?: return emptyList()
    val floorZ = ChunkCoords.standingZ(worldService.config, building.floorElevation)

    return placedIn(placed, floorZ, kind).map { it.position }
  }

  /** [prefab]'s anchors of [kind] and the way each one faces, with its ground floor at [floorZ]. */
  fun placedIn(prefab: SettlementSite.Prefab, floorZ: Long, kind: AnchorKind): List<PlacedAnchor> {
    val origin = Vec3L(prefab.originX, prefab.originY, floorZ)

    return prefabs.of(prefab.id).anchors
      .filter { it.kind == kind }
      .map { PlacedAnchor(PrefabPlacement.pointOf(origin, it.x, it.y, it.z, prefab.turns), PrefabPlacement.yawOf(it.facing + prefab.turns)) }
  }

  /** The first kind of anchor [building] has, in the order asked, or empty when it has none of them. */
  fun firstOf(building: SettlementSite.Building, vararg kinds: AnchorKind): List<Vec3L> {
    for (kind in kinds) {
      val found = anchorsOf(building, kind)
      if (found.isNotEmpty()) return found
    }

    return emptyList()
  }
}
