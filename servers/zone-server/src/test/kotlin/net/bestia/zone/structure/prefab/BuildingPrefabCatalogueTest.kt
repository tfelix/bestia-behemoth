package net.bestia.zone.structure.prefab

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.SerializationFeature
import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.civ.BuildingPrefab
import net.bestia.worldgen.civ.BuildingPrefabs
import net.bestia.worldgen.civ.RoofShape
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.structure.StructurePieceCatalogue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.assertTrue

/**
 * The shipped prefabs load and can be built, a broken one is caught, and the client's copy is the one the server
 * builds. Run with `UPDATE_GOLDEN=1` to rewrite the client's copy.
 */
class BuildingPrefabCatalogueTest {

  private val pieces = StructurePieceCatalogue().apply { load() }
  private val catalogue = BuildingPrefabCatalogue(pieces).apply { load() }

  @Test
  fun `every prefab worldgen places has a file, and each can be built`() {
    assertEquals(BuildingPrefabs.ALL, catalogue.all().map { it.prefab })
  }

  @Test
  fun `a ground floor missing a wall is open to the outside`() {
    val shell = catalogue.of(COTTAGE)
    val eastWall = shell.pieces.filter { it.kind == StaticEntityKind.STRUCTURE_WALL && it.turns == 0 && it.z == 0 }

    val problems = PrefabCheck(pieces).problemsOf(shell.copy(pieces = shell.pieces - eastWall.first()))

    assertTrue(problems.any { "open to the outside" in it }, "$problems")
  }

  @Test
  fun `a doorway bricked up with a wall is caught`() {
    val shell = catalogue.of(COTTAGE)
    val bricked = shell.pieces.map {
      if (it.kind == StaticEntityKind.STRUCTURE_DOORWAY) it.copy(kind = StaticEntityKind.STRUCTURE_WALL) else it
    }

    val problems = PrefabCheck(pieces).problemsOf(shell.copy(pieces = bricked))

    assertTrue(problems.any { "is walled" in it }, "$problems")
  }

  @Test
  fun `a floor with nothing under it hangs in the air`() {
    val prefab = BuildingPrefab(99, "float", setOf(BuildingFunction.RESIDENCE), 2, 2, 2, 0)
    val floating = BuildingPrefabLayout(
      prefab, RoofShape.FLAT, listOf(PrefabPiece(StaticEntityKind.STRUCTURE_FLOOR, 0, 0, 3, 0)), emptyList()
    )

    val problems = PrefabCheck(pieces).problemsOf(floating)

    assertTrue(problems.any { "hangs in the air" in it }, "$problems")
  }

  @Test
  fun `a temple without its idol, or with a pew in the wall, is caught`() {
    val temple = catalogue.of(TEMPLE)
    val idol = temple.anchors.first { it.kind == AnchorKind.IDOL }
    val pew = temple.anchors.first { it.kind == AnchorKind.PEW }
    val broken = temple.anchors - idol - pew + pew.copy(x = 0)

    val problems = PrefabCheck(pieces).problemsOf(temple.copy(anchors = broken))

    assertTrue(problems.any { "one IDOL, not 0" in it }, "$problems")
    assertTrue(problems.any { "PEW at (0, " in it }, "$problems")
  }

  @Test
  fun `a bed one gets into through the wall is caught`() {
    val cottage = catalogue.of(COTTAGE)
    val turned = cottage.anchors.map { if (it.kind == AnchorKind.BED) it.copy(facing = 0) else it }

    val problems = PrefabCheck(pieces).problemsOf(cottage.copy(anchors = turned))

    assertTrue(problems.any { "no room on the side" in it }, "$problems")
  }

  @Test
  fun `the client's copy matches what the server builds`() {
    val mapper = ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT)
    // Jackson's pretty printer breaks lines the platform's way.
    val expected = mapper.writeValueAsString(catalogue.all().map(::clientView)).replace("\r\n", "\n") + "\n"

    if (System.getenv("UPDATE_GOLDEN") != null) CLIENT_COPY.writeText(expected)

    assertEquals(expected, CLIENT_COPY.readText().replace("\r\n", "\n"), "run with UPDATE_GOLDEN=1")
  }

  /** What the client draws and walks: pieces by kind ordinal, already expanded. */
  private fun clientView(layout: BuildingPrefabLayout): Map<String, Any> {
    val prefab = layout.prefab

    return linkedMapOf(
      "id" to prefab.id,
      "name" to prefab.name,
      "width" to prefab.width,
      "depth" to prefab.depth,
      "storeys" to prefab.storeys,
      "doorX" to prefab.doorX,
      "roof" to layout.roof.name,
      "wings" to prefab.parts.map { listOf(it.x, it.y, it.width, it.depth) },
      "pieces" to layout.pieces.map { listOf(it.kind.ordinal, it.x, it.y, it.z, it.turns) },
      "anchors" to layout.anchors.map { listOf(it.kind.name, it.x, it.y, it.z, it.facing) },
    )
  }

  private companion object {
    const val COTTAGE = 1
    const val TEMPLE = 15

    val CLIENT_COPY = File("../../clients/godot/src/Game/World/Prefabs/prefabs.json")
  }
}
