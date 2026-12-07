package net.bestia.zone.prop.piece

import jakarta.annotation.PostConstruct
import net.bestia.worldgen.civ.BuildingChannels
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.vector.Aabb
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.FootprintFeature
import net.bestia.worldgen.voxel.BuildingProps
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.prop.PropRestoration
import net.bestia.zone.prop.WorldObjectDivergenceRegistry
import net.bestia.zone.prop.piece.net.StructurePrefabEntry
import net.bestia.zone.structure.GeneratedStructureCells
import net.bestia.zone.structure.StructureCell
import net.bestia.zone.structure.StructurePieceCatalogue
import net.bestia.zone.structure.prefab.BuildingPrefabCatalogue
import net.bestia.zone.structure.prefab.PrefabPlacement
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.stream.ChunkCoords
import org.springframework.stereotype.Service
import kotlin.math.floor

/**
 * The walls, floors and roofs of the world's own buildings, as cells: each building's prefab, turned and set where
 * the town put it. Nothing is stored. A column's cells are worked out from the building features the first time it
 * is asked, and a building that is destroyed has none until it is rebuilt.
 *
 * Tick thread only, like the cell index that asks.
 */
@Service
class PrefabCells(
  private val worldService: WorldService,
  private val prefabs: BuildingPrefabCatalogue,
  private val pieces: StructurePieceCatalogue,
  private val divergence: WorldObjectDivergenceRegistry,
  private val restoration: PropRestoration,
) : GeneratedStructureCells {

  /**
   * One building in one column: the cells of it standing there.
   *
   * @property owned the building as a client is told about it, set only in the column its centre is in, so each
   *   building goes to a client once however many columns it reaches
   */
  private class Standing(val propId: Long, val cells: List<StructureCell>, val owned: StructurePrefabEntry?)

  /** Packed column -> the buildings standing in it. Most recently asked last, and bounded. */
  private val columns = object : LinkedHashMap<Long, List<Standing>>(MAX_COLUMNS, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, List<Standing>>?): Boolean {
      return size > MAX_COLUMNS
    }
  }

  /**
   * Building -> the chunks its cells are in, for every building whose cells were ever worked out. Kept for good,
   * unlike [columns]: the index may still hold a chunk's cells after this has forgotten the column. One small set per
   * building seen.
   */
  private val chunksOf = HashMap<Long, MutableSet<ChunkPos>>()

  private val listeners = ArrayList<(Collection<ChunkPos>) -> Unit>()

  /** Destroyed, razed, rebuilt: every change to a building is a change to its divergence row. */
  @PostConstruct
  fun listen() {
    divergence.onChanged { propId, _ -> changed(propId) }
  }

  override fun onChanged(listener: (Collection<ChunkPos>) -> Unit) {
    listeners += listener
  }

  /** The standing prefab buildings whose centre is in this column, for the client to build itself. */
  fun prefabsOwnedBy(chunkX: Int, chunkY: Int): List<StructurePrefabEntry> {
    return columnOf(chunkX, chunkY).mapNotNull { building ->
      building.owned?.takeUnless { restoration.isDestroyed(building.propId) }
    }
  }

  override fun cellsIn(chunk: ChunkPos): List<StructureCell> {
    val standing = columnOf(chunk.x, chunk.y)
    if (standing.isEmpty()) return emptyList()

    val height = worldService.config.chunkHeight.toLong()
    val out = ArrayList<StructureCell>()
    for (building in standing) {
      if (restoration.isDestroyed(building.propId)) continue
      building.cells.filterTo(out) { Math.floorDiv(it.z, height).toInt() == chunk.z }
    }

    return out
  }

  /**
   * Tells the index which chunks to rebuild. [columns] stays: it holds the building's cells whether or not it stands,
   * and [cellsIn] asks which buildings stand on every read.
   */
  private fun changed(propId: Long) {
    val chunks = chunksOf[propId] ?: return

    listeners.forEach { it(chunks.toList()) }
  }

  private fun columnOf(chunkX: Int, chunkY: Int): List<Standing> {
    val column = pack(chunkX, chunkY)
    columns[column]?.let { return it }

    val config = worldService.config
    val size = config.chunkSize * config.voxelSize
    val area = Aabb(
      chunkX * size - REACH_METRES, chunkY * size - REACH_METRES,
      (chunkX + 1) * size + REACH_METRES, (chunkY + 1) * size + REACH_METRES
    )

    val standing = worldService.generated.world.features.query(area)
      .asSequence()
      .filter { it.kind == FeatureKind.BUILDING }
      .filterIsInstance<FootprintFeature>()
      .mapNotNull { footprint -> runCatching { buildingIn(footprint, chunkX, chunkY) }.getOrNull() }
      .toList()

    columns[column] = standing

    return standing
  }

  /** Null for a building with no cell in this column. A fortification has no prefab channel and throws. */
  private fun buildingIn(footprint: FootprintFeature, chunkX: Int, chunkY: Int): Standing? {
    val layout = prefabs.of(footprint.attribute(BuildingChannels.PREFAB).toInt())
    val turns = footprint.attribute(BuildingChannels.PREFAB_TURNS).toInt()
    val originX = footprint.attribute(BuildingChannels.PREFAB_ORIGIN_X).toLong()
    val originY = footprint.attribute(BuildingChannels.PREFAB_ORIGIN_Y).toLong()
    // The voxel the floor surface is in: the slab fills it from below, and the walls stand in it.
    val floorZ = floor(footprint.attribute(BuildingChannels.FLOOR_ELEVATION) / worldService.config.voxelSize).toLong()

    val config = worldService.config
    val cells = PrefabPlacement.cellsOf(layout, pieces, Vec3L(originX, originY, floorZ), turns).filter { cell ->
      val at = ChunkCoords.localise(config, cell.x, cell.y, cell.z)
      at != null && at.chunk.x == chunkX && at.chunk.y == chunkY
    }
    if (cells.isEmpty()) return null

    val propId = BuildingProps.propIdAt(footprint.center.x, footprint.center.y)
    val height = config.chunkHeight.toLong()
    cells.mapTo(chunksOf.getOrPut(propId) { HashSet() }) { ChunkPos(chunkX, chunkY, Math.floorDiv(it.z, height).toInt()) }

    val centredHere = config.chunkOf(footprint.center.x) == chunkX && config.chunkOf(footprint.center.y) == chunkY
    val owned = if (centredHere) {
      StructurePrefabEntry(layout.prefab.id, Math.floorMod(turns, 4), originX.toInt(), originY.toInt(), floorZ.toInt())
    } else {
      null
    }

    return Standing(propId, cells, owned)
  }

  private companion object {
    /** Further than the longest prefab reaches from a column it stands in. */
    const val REACH_METRES = 32.0

    /** Columns remembered: a city and its surroundings. */
    const val MAX_COLUMNS = 4096

    fun pack(x: Int, y: Int): Long {
      return (x.toLong() shl 32) or (y.toLong() and 0xFFFFFFFFL)
    }
  }
}
