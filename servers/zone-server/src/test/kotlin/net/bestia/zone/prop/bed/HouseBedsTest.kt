package net.bestia.zone.prop.bed

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.civ.BuildingChannels
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.pipeline.GeneratedWorld
import net.bestia.worldgen.pipeline.TestWorlds
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.FootprintFeature
import net.bestia.worldgen.voxel.BuildingProps
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.prop.WorldObjectSite
import net.bestia.zone.structure.StructurePieceCatalogue
import net.bestia.zone.structure.prefab.AnchorKind
import net.bestia.zone.structure.prefab.BuildingAnchors
import net.bestia.zone.structure.prefab.BuildingPrefabCatalogue
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSite
import org.junit.jupiter.api.Test
import kotlin.math.floor
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HouseBedsTest {

  private val worldService = mockk<WorldService> {
    every { generated } returns world
    every { config } returns world.config
  }
  private val prefabs = BuildingPrefabCatalogue(StructurePieceCatalogue().apply { load() }).apply { load() }
  private val sut = HouseBeds(worldService, BuildingAnchors(prefabs, worldService), PropKindRegistry().also { it.load() })

  private val houses = world.world.features.all()
    .filter { it.kind == FeatureKind.BUILDING }
    .filterIsInstance<FootprintFeature>()
    .filter { bedSpotsOf(it) > 0 }
    .take(HOUSES)

  @Test
  fun `every bed spot of a house gets one bed on its storey, in the chunk it stands in`() {
    assertTrue(houses.isNotEmpty())

    for (house in houses) {
      val id = BuildingProps.propIdAt(house.center.x, house.center.y)
      val beds = chunksAround(house).flatMap { chunk -> sut.sitesIn(chunk).onEach { assertEquals(chunk, chunkOf(it)) } }
        .filter { it.buildingId == id }

      assertEquals(bedSpotsOf(house), beds.map { it.position }.distinct().size)
      assertEquals(bedSpotsOf(house), beds.size)
      val floorZ = floor(house.attribute(BuildingChannels.FLOOR_ELEVATION)).toLong()
      assertTrue(beds.all { (it.position.z - floorZ) in listOf(0L, STOREY) }, "${beds.map { it.position.z }} over a floor at $floorZ")
    }
  }

  private fun bedSpotsOf(house: FootprintFeature): Int {
    val prefab = SettlementSite.Prefab.of(house) ?: return 0

    return prefabs.of(prefab.id).anchors.count { it.kind == AnchorKind.BED }
  }

  private fun chunksAround(house: FootprintFeature): List<ChunkPos> {
    val size = world.config.chunkSize * world.config.voxelSize
    val x = floor(house.center.x / size).toInt()
    val y = floor(house.center.y / size).toInt()

    return (-1..1).flatMap { dx -> (-1..1).map { dy -> ChunkPos(x + dx, y + dy, 0) } }
  }

  private fun chunkOf(site: WorldObjectSite): ChunkPos {
    val size = world.config.chunkSize.toLong()

    return ChunkPos(Math.floorDiv(site.position.x, size).toInt(), Math.floorDiv(site.position.y, size).toInt(), 0)
  }

  private companion object {
    const val HOUSES = 60
    const val STOREY = 3L

    val world: GeneratedWorld
      get() {
        return TestWorlds.get(WorldConfig(seed = 9001L, widthCells = 48, heightCells = 48))
      }
  }
}
