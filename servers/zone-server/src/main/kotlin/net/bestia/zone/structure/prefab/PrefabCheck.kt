package net.bestia.zone.structure.prefab

import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.civ.BuildingPrefab
import net.bestia.worldgen.derived.Edges
import net.bestia.worldgen.voxel.Occupancy
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.structure.StructureCell
import net.bestia.zone.structure.StructurePieceCatalogue
import net.bestia.zone.structure.StructureRasterizer
import net.bestia.zone.structure.StructureSupport

/**
 * What is wrong with a prefab, as sentences: an empty list means it can be built.
 *
 * Checked the way the game would build it - every piece rasterised, overlap and support judged by the same rules a
 * player's kit is - plus what a house needs that a heap of pieces does not: a ground floor closed all round but for
 * its door.
 */
class PrefabCheck(private val catalogue: StructurePieceCatalogue) {

  fun problemsOf(layout: BuildingPrefabLayout): List<String> {
    val problems = ArrayList<String>()
    val name = layout.prefab.name

    val unknown = layout.pieces.filterNot { catalogue.isPiece(it.kind) }
    if (unknown.isNotEmpty()) return listOf("$name uses ${unknown.map { it.kind }.toSet()}, which are not pieces")

    val cellsByPiece = layout.pieces.map(::cellsOf)
    problems += outOfBounds(layout, cellsByPiece)
    problems += overlaps(layout, cellsByPiece)
    problems += unsupported(layout, cellsByPiece)
    problems += groundFloorGaps(layout, cellsByPiece.flatten())
    problems += misplacedAnchors(layout)
    problems += misplacedFurnishings(layout)

    return problems.map { "$name: $it" }
  }

  private fun cellsOf(piece: PrefabPiece): List<StructureCell> {
    val origin = Vec3L(piece.x.toLong(), piece.y.toLong(), piece.z.toLong())

    return StructureRasterizer.rasterize(catalogue.of(piece.kind), origin, piece.turns)
  }

  /** A wall writes into the cell across its border too, so the box is one cell wider than the footprint. */
  private fun outOfBounds(layout: BuildingPrefabLayout, cellsByPiece: List<List<StructureCell>>): List<String> {
    val prefab = layout.prefab
    val top = prefab.storeys * STOREY_CELLS

    return layout.pieces.indices.mapNotNull { i ->
      val outside = cellsByPiece[i].firstOrNull {
        it.x !in -1..prefab.width || it.y !in -1..prefab.depth || it.z !in 0..top
      }
      outside?.let { "${describe(layout.pieces[i])} reaches outside the building at (${it.x}, ${it.y}, ${it.z})" }
    }
  }

  private fun overlaps(layout: BuildingPrefabLayout, cellsByPiece: List<List<StructureCell>>): List<String> {
    val fillOwner = HashMap<Triple<Long, Long, Long>, Int>()
    val edgesAt = HashMap<Triple<Long, Long, Long>, Int>()
    val problems = ArrayList<String>()

    cellsByPiece.forEachIndexed { i, cells ->
      for (cell in cells) {
        val at = Triple(cell.x, cell.y, cell.z)
        if (cell.fill != Occupancy.EMPTY) {
          fillOwner.put(at, i)?.let { problems += "${describe(layout.pieces[i])} fills a cell ${describe(layout.pieces[it])} fills" }
        }
        val standing = edgesAt[at] ?: Edges.NONE
        if (standing and cell.edges != Edges.NONE) {
          problems += "${describe(layout.pieces[i])} puts a wall where another stands at $at"
        }
        edgesAt[at] = standing or cell.edges
      }
    }

    return problems
  }

  /** The ground floor stands on the building's slab, so every piece in the bottom layer is grounded. */
  private fun unsupported(layout: BuildingPrefabLayout, cellsByPiece: List<List<StructureCell>>): List<String> {
    val support = StructureSupport()
    support.addAll(layout.pieces.indices.map { i ->
      val piece = catalogue.of(layout.pieces[i].kind)
      StructureSupport.PlacedPiece(i.toLong(), piece.material, cellsByPiece[i], cellsByPiece[i].any { it.z == 0L })
    })

    return layout.pieces.indices.mapNotNull { i ->
      val minimum = catalogue.of(layout.pieces[i].kind).material.minStability
      val stability = support.stabilityOf(i.toLong())
      if (stability < minimum) "${describe(layout.pieces[i])} hangs in the air (stability $stability)" else null
    }
  }

  /**
   * Floods the ground floor from outside. With the door shut nothing inside may be reached, and no cell of the open
   * doorway may be walled at any height a body fills.
   */
  private fun groundFloorGaps(layout: BuildingPrefabLayout, cells: List<StructureCell>): List<String> {
    val prefab = layout.prefab
    val edges = HashMap<Pair<Long, Long>, Int>()
    cells.filter { it.z == 0L }.forEach { edges.merge(it.x to it.y, it.edges, Int::or) }

    val doorway = (prefab.doorX until prefab.doorX + DOORWAY_CELLS).map { x ->
      Threshold(doorstep = x.toLong() to -1L, inside = x.toLong() to 0L)
    }
    val problems = ArrayList<String>()

    val reachedShut = flood(prefab.width, prefab.depth, edges, shut = doorway)
    // The corner an L leaves free is outside: only a cell under the roof can leak.
    val leak = reachedShut.firstOrNull { (x, y) -> prefab.covers(x.toInt(), y.toInt()) }
    if (leak != null) problems += "the ground floor is open to the outside at $leak, not only through its door"

    val doorBlocked = (0 until STOREY_CELLS).any { z ->
      cells.any { cell -> cell.z == z.toLong() && doorway.any { blocks(cell, it.doorstep, it.inside) } }
    }
    if (doorBlocked) problems += "the door at x = ${prefab.doorX} is walled"

    return problems
  }

  private fun misplacedAnchors(layout: BuildingPrefabLayout): List<String> {
    val prefab = layout.prefab

    return layout.anchors.mapNotNull { anchor ->
      val inside = prefab.covers(anchor.x, anchor.y)
      val onAFloor = anchor.z % STOREY_CELLS == 0 && anchor.z / STOREY_CELLS in 0 until prefab.storeys
      if (inside && onAFloor) null else "${anchor.kind} at (${anchor.x}, ${anchor.y}, ${anchor.z}) is not on a floor inside"
    }
  }

  /**
   * A furnishing stands in the room, clear of the walls, and a temple has the one altar and idol it is built round,
   * and a place for a second god's idol.
   */
  private fun misplacedFurnishings(layout: BuildingPrefabLayout): List<String> {
    val prefab = layout.prefab
    val furnishings = layout.anchors.filter { it.kind.isFurnishing }
    val problems = ArrayList<String>()

    furnishings.filterNot { clearOfWalls(prefab, it.x, it.y) && it.facing in 0..3 }
      .forEach { problems += "${it.kind} at (${it.x}, ${it.y}) stands against a wall or faces nowhere" }

    furnishings.filter { it.kind == AnchorKind.BED && !canGetInto(prefab, it) }
      .forEach { problems += "the bed at (${it.x}, ${it.y}) has no room on the side one gets in from" }

    if (BuildingFunction.TEMPLE in prefab.functions) {
      for (kind in listOf(AnchorKind.ALTAR, AnchorKind.IDOL, AnchorKind.SIDE_IDOL)) {
        val count = furnishings.count { it.kind == kind }
        if (count != 1) problems += "a temple needs one $kind, not $count"
      }
    }

    return problems
  }

  /** A bed reaches half a cell past its own, so a body beside it stands two cells away. */
  private fun canGetInto(prefab: BuildingPrefab, bed: PrefabAnchor): Boolean {
    val (dx, dy) = when (bed.facing) {
      0 -> 2 to 0
      1 -> 0 to -2
      2 -> -2 to 0
      else -> 0 to 2
    }

    return prefab.covers(bed.x + dx, bed.y + dy)
  }

  /** Whether the cell and the four beside it are all indoors, so nothing there stands in a wall's cell. */
  private fun clearOfWalls(prefab: BuildingPrefab, x: Int, y: Int): Boolean {
    return prefab.covers(x, y) && STEPS.all { (dx, dy) -> prefab.covers(x + dx.toInt(), y + dy.toInt()) }
  }

  private fun flood(
    width: Int,
    depth: Int,
    edges: Map<Pair<Long, Long>, Int>,
    shut: List<Threshold>,
  ): Set<Pair<Long, Long>> {
    val start = -1L to -1L
    val reached = hashSetOf(start)
    val open = ArrayDeque(listOf(start))

    while (open.isNotEmpty()) {
      val (x, y) = open.removeFirst()
      for ((dx, dy) in STEPS) {
        val next = x + dx to y + dy
        if (next.first !in -1L..width.toLong() || next.second !in -1L..depth.toLong()) continue
        if (next in reached) continue
        if (shut.any { it.joins(x to y, next) }) continue

        val crossing = Edges.crossedBy(dx.toInt(), dy.toInt())
        val blocked = (edges[x to y] ?: Edges.NONE) and crossing != Edges.NONE ||
            (edges[next] ?: Edges.NONE) and Edges.opposite(crossing) != Edges.NONE
        if (blocked) continue

        reached += next
        open += next
      }
    }

    return reached
  }

  private fun blocks(cell: StructureCell, from: Pair<Long, Long>, to: Pair<Long, Long>): Boolean {
    val crossing = Edges.crossedBy((to.first - from.first).toInt(), (to.second - from.second).toInt())

    return (cell.x to cell.y == from && cell.edges and crossing != Edges.NONE) ||
        (cell.x to cell.y == to && cell.edges and Edges.opposite(crossing) != Edges.NONE)
  }

  private fun describe(piece: PrefabPiece): String {
    return "${piece.kind.name.removePrefix("STRUCTURE_")} at (${piece.x}, ${piece.y}, ${piece.z}) turned ${piece.turns}"
  }

  /** One cell's width of the doorway, by the cells on both sides of it. */
  private data class Threshold(val doorstep: Pair<Long, Long>, val inside: Pair<Long, Long>) {

    fun joins(from: Pair<Long, Long>, to: Pair<Long, Long>): Boolean {
      return (from == doorstep && to == inside) || (from == inside && to == doorstep)
    }
  }

  private companion object {
    /** A storey is three cells: three metres of wall. */
    const val STOREY_CELLS = 3

    /** A doorway is open over its whole piece. */
    const val DOORWAY_CELLS = 2

    val STEPS = listOf(1L to 0L, -1L to 0L, 0L to 1L, 0L to -1L)
  }
}
