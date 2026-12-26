package net.bestia.zone.prop.bed

import net.bestia.worldgen.civ.BuildingChannels
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.vector.Aabb
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.FootprintFeature
import net.bestia.worldgen.voxel.BuildingProps
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.prop.WorldObjectSite
import net.bestia.zone.prop.WorldObjectSource
import net.bestia.zone.structure.prefab.AnchorKind
import net.bestia.zone.structure.prefab.BuildingAnchors
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSite
import org.springframework.stereotype.Component
import kotlin.math.floor

/** A bed at every bed spot of the town buildings, where their residents sleep. */
@Component
class HouseBeds(
  private val worldService: WorldService,
  private val anchors: BuildingAnchors,
  private val propKinds: PropKindRegistry,
) : WorldObjectSource {

  override val kinds: Set<StaticEntityKind> = setOf(StaticEntityKind.BED)

  override val readsGeneratedWorldOnly: Boolean = true

  override fun sitesIn(chunk: ChunkPos): List<WorldObjectSite> {
    val config = worldService.config
    val size = config.chunkSize * config.voxelSize
    val area = Aabb(
      chunk.x * size - REACH_METRES, chunk.y * size - REACH_METRES,
      (chunk.x + 1) * size + REACH_METRES, (chunk.y + 1) * size + REACH_METRES,
    )

    return worldService.generated.world.features.query(area)
      .filter { it.kind == FeatureKind.BUILDING }
      .filterIsInstance<FootprintFeature>()
      .flatMap(::bedsOf)
      .filter { standsIn(chunk, it) }
  }

  private fun bedsOf(footprint: FootprintFeature): List<WorldObjectSite> {
    val prefab = SettlementSite.Prefab.of(footprint) ?: return emptyList()
    // The voxel the floor surface is in, where `PrefabCells` stands the walls.
    val floorZ = floor(footprint.attribute(BuildingChannels.FLOOR_ELEVATION) / worldService.config.voxelSize).toLong()
    val heightDm = propKinds.of(StaticEntityKind.BED).collider.height * 10

    return anchors.placedIn(prefab, floorZ, AnchorKind.BED).map {
      WorldObjectSite(
        kind = StaticEntityKind.BED,
        propId = 0,
        position = it.position,
        variant = 0,
        heightDm = heightDm.toInt(),
        yaw = it.yaw,
        buildingId = BuildingProps.propIdAt(footprint.center.x, footprint.center.y),
      )
    }
  }

  private fun standsIn(chunk: ChunkPos, bed: WorldObjectSite): Boolean {
    val chunkSize = worldService.config.chunkSize.toLong()

    return Math.floorDiv(bed.position.x, chunkSize) == chunk.x.toLong() && Math.floorDiv(bed.position.y, chunkSize) == chunk.y.toLong()
  }

  private companion object {
    /** Further than any building's furthest bed is from its centre. */
    const val REACH_METRES = 32.0
  }
}
