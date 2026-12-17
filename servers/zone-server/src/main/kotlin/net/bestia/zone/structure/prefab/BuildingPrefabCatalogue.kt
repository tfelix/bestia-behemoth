package net.bestia.zone.structure.prefab

import com.fasterxml.jackson.databind.MapperFeature
import com.fasterxml.jackson.databind.PropertyNamingStrategies
import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.kotlinModule
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.civ.BuildingPrefab
import net.bestia.worldgen.civ.BuildingPrefabs
import net.bestia.worldgen.civ.PrefabWing
import net.bestia.worldgen.civ.RoofShape
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.structure.StructurePieceCatalogue
import org.springframework.core.io.support.PathMatchingResourcePatternResolver
import org.springframework.stereotype.Service

/**
 * The town buildings' prefabs, from the `prefabs` folder: the pieces each is built from, and the spots inside it.
 *
 * Refuses to boot on a prefab that disagrees with worldgen's outline of it, or that [PrefabCheck] could not build.
 */
@Service
class BuildingPrefabCatalogue(
  private val pieces: StructurePieceCatalogue,
) {

  /** `repeat-x`/`repeat-y` copies a piece along the grid, [step] metres apart, so a wall run is one line. */
  private class PieceDto(
    val kind: String,
    val x: Int = 0,
    val y: Int = 0,
    val z: Int = 0,
    val turns: Int = 0,
    val repeatX: Int = 1,
    val repeatY: Int = 1,
    val step: Int = 2,
  )

  private class AnchorDto(
    val kind: AnchorKind,
    val x: Int,
    val y: Int,
    val z: Int = 0,
    val facing: Int = 0,
  )

  private class WingDto(
    val x: Int,
    val y: Int,
    val width: Int,
    val depth: Int,
  )

  private class PrefabDto(
    val id: Int,
    val name: String,
    val functions: Set<BuildingFunction>,
    val width: Int,
    val depth: Int,
    val storeys: Int,
    val doorX: Int,
    val roof: RoofShape,
    val wings: List<WingDto> = emptyList(),
    val pieces: List<PieceDto>,
    val anchors: List<AnchorDto> = emptyList(),
  )

  private val byId = HashMap<Int, BuildingPrefabLayout>()

  @PostConstruct
  fun load() {
    val mapper = JsonMapper.builder(YAMLFactory())
      .addModule(kotlinModule())
      .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
      .propertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE)
      .build()

    // "classpath*:" so a test resource root cannot shadow the main one; see `AiProfileRegistry`.
    val resources = PathMatchingResourcePatternResolver().getResources("classpath*:$FOLDER/*.yml")
    for (resource in resources) {
      val dto = resource.inputStream.use { mapper.readValue(it, PrefabDto::class.java) }
      val layout = toLayout(dto, resource.filename ?: "?")
      require(byId.put(dto.id, layout) == null) { "prefab ${dto.id} is defined twice" }
    }

    val missing = BuildingPrefabs.ALL.filterNot { it.id in byId }
    require(missing.isEmpty()) { "worldgen places prefabs with no file in $FOLDER/: ${missing.map { it.name }}" }

    val check = PrefabCheck(pieces)
    val problems = byId.values.sortedBy { it.prefab.id }.flatMap(check::problemsOf)
    check(problems.isEmpty()) { "building prefabs cannot be built:\n  " + problems.joinToString("\n  ") }

    LOG.info { "Loaded ${byId.size} building prefabs" }
  }

  fun of(id: Int): BuildingPrefabLayout {
    return byId[id] ?: throw IllegalArgumentException("no building prefab $id")
  }

  fun all(): List<BuildingPrefabLayout> {
    return byId.values.sortedBy { it.prefab.id }
  }

  private fun toLayout(dto: PrefabDto, file: String): BuildingPrefabLayout {
    val wings = dto.wings.map { PrefabWing(it.x, it.y, it.width, it.depth) }
    val outline = BuildingPrefab(dto.id, dto.name, dto.functions, dto.width, dto.depth, dto.storeys, dto.doorX, wings)
    val expected = BuildingPrefabs.ALL.firstOrNull { it.id == dto.id }
    require(outline == expected) { "$file says $outline, worldgen's BuildingPrefabs says $expected" }

    val expanded = dto.pieces.flatMap { piece ->
      require(piece.repeatX >= 1 && piece.repeatY >= 1) { "$file repeats a ${piece.kind} fewer than once" }
      val kind = kindOf(piece.kind, file)
      (0 until piece.repeatX).flatMap { i ->
        (0 until piece.repeatY).map { j ->
          PrefabPiece(kind, piece.x + i * piece.step, piece.y + j * piece.step, piece.z, Math.floorMod(piece.turns, 4))
        }
      }
    }

    return BuildingPrefabLayout(outline, dto.roof, expanded, dto.anchors.map { PrefabAnchor(it.kind, it.x, it.y, it.z, it.facing) })
  }

  /** `WALL` for `STRUCTURE_WALL`: every kind a prefab can use is a building piece. */
  private fun kindOf(name: String, file: String): StaticEntityKind {
    val full = if (name.startsWith(PIECE_PREFIX)) name else PIECE_PREFIX + name.uppercase()
    val kind = StaticEntityKind.entries.firstOrNull { it.name == full }
    requireNotNull(kind) { "$file uses $name, which is no static entity kind" }
    require(pieces.isPiece(kind)) { "$file uses $name, which is not a building piece" }

    return kind
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val FOLDER = "prefabs"
    const val PIECE_PREFIX = "STRUCTURE_"
  }
}
