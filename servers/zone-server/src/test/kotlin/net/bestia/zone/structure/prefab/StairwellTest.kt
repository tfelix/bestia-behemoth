package net.bestia.zone.structure.prefab

import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.derived.AgentProfile
import net.bestia.worldgen.derived.DerivedStore
import net.bestia.worldgen.voxel.BlockType
import net.bestia.worldgen.voxel.VoxelChunk
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.navigation.NavigationConfig
import net.bestia.zone.navigation.TestNavigation
import net.bestia.zone.navigation.graph.MacroGraphService
import net.bestia.zone.navigation.local.LocalWalkQuery
import net.bestia.zone.structure.Roofs
import net.bestia.zone.structure.StructureCellIndex
import net.bestia.zone.structure.StructurePieceCatalogue
import net.bestia.zone.travel.JourneyEndedEvent
import net.bestia.zone.travel.JourneyOrder
import net.bestia.zone.travel.TravelConfig
import net.bestia.zone.travel.TravelTestWorld
import net.bestia.zone.travel.knowledge.RouteKnowledge
import net.bestia.zone.world.stream.ChunkService
import net.bestia.zone.world.stream.ChunkWalkQuery
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The way between the storeys of every shipped house, as a click upstairs or downstairs walks it. */
class StairwellTest {

  private val world = WorldConfig(seed = 1L)
  private val pieces = StructurePieceCatalogue().apply { load() }
  private val catalogue = BuildingPrefabCatalogue(pieces).apply { load() }

  /** Flat sand stood on at 1. */
  private val ground = VoxelChunk(ChunkPos(0, 0, 0), world.chunkSize, world.chunkHeight).apply {
    for (y in 0 until world.chunkSize) {
      for (x in 0 until world.chunkSize) this[x, y, 0] = BlockType.SAND
    }
  }

  @ParameterizedTest
  @ValueSource(ints = [2, 3, 4, 5, 8, 9, 16, 20, 21, 23, 27, 28])
  fun `every room upstairs is walked to from the door and back`(id: Int) {
    val house = catalogue.of(id)
    val walk = walkQuery(cellsOf(house))
    val navigation = TestNavigation.service(walk)
    val door = ORIGIN + Vec3L(house.prefab.doorX.toLong(), 0, 0)

    for (room in upstairsOf(house, walk)) {
      val up = assertNotNull(navigation.pathTo(door, navigation.withinSearchSpan(door, room)), "up to $room")
      assertEquals(room, up.last())
      val down = assertNotNull(navigation.pathTo(room, navigation.withinSearchSpan(room, door)), "down from $room")
      assertEquals(door, down.last())
    }
  }

  @ParameterizedTest
  @ValueSource(ints = [2, 3, 4, 5, 8, 9, 16, 20, 21, 23, 27, 28])
  fun `the stairs fill their hole, and the roof covers whoever stands at their foot`(id: Int) {
    val house = catalogue.of(id)
    val index = cellsOf(house)

    for ((x, y) in coveredCellsOf(house)) {
      val at = ORIGIN + Vec3L(x, y, 0)
      val isOpenAbove = !index.isFilled(at.x, at.y, at.z + STOREY)
      if (isOpenAbove) assertTrue(index.isFilled(at.x, at.y, at.z), "no stairs under the hole at ($x, $y)")

      val reach = BODY_HEIGHT..Roofs.REACH_METRES.toInt()
      assertTrue(reach.any { index.isFilled(at.x, at.y, at.z + it) }, "no roof over ($x, $y)")
    }
  }

  @Test
  fun `a journey to the room overhead ends upstairs and not under it`() {
    val walk = walkQuery(cellsOf(catalogue.of(HOUSE)))
    val config = TravelConfig()
    val ended = ArrayList<JourneyEndedEvent>()
    val noGraph = MacroGraphService(TestNavigation.noMacroGraph(), walk, NavigationConfig())
    val travel = TravelTestWorld(walk, noGraph, config, RouteKnowledge(config), ended::add)
    val below = ORIGIN + Vec3L(4, 3, 0)
    val above = Vec3L(below.x, below.y, UPSTAIRS)
    val walker = travel.bestiaAt(1L, below)

    for (target in listOf(above, below)) {
      ended.clear()
      travel.journeys.start(travel.world, walker, listOf(target), JourneyOrder.PLAYER)
      repeat(1_200) { if (ended.isEmpty() || travel.isWalking(walker)) travel.tick() }

      assertNull(ended.single().failure)
      assertEquals(target, travel.positionOf(walker))
    }
  }

  private fun cellsOf(house: BuildingPrefabLayout): StructureCellIndex {
    val built = PrefabPlacement.cellsOf(house, pieces, ORIGIN, 0)
    return StructureCellIndex(world, generated = { built }) { it }
  }

  private fun coveredCellsOf(house: BuildingPrefabLayout): List<Pair<Long, Long>> {
    return (0 until house.prefab.width).flatMap { x -> (0 until house.prefab.depth).map { y -> x to y } }
      .filter { (x, y) -> house.prefab.covers(x, y) }
      .map { (x, y) -> x.toLong() to y.toLong() }
  }

  /** A scattering of upstairs tiles, the corners among them. */
  private fun upstairsOf(house: BuildingPrefabLayout, walk: LocalWalkQuery): List<Vec3L> {
    val last = Vec3L(house.prefab.width - 1L, house.prefab.depth - 1L, 0)
    return coveredCellsOf(house)
      .filter { (x, y) -> (x % 4 == 0L || x == last.x) && (y % 4 == 0L || y == last.y) }
      .map { (x, y) -> Vec3L(ORIGIN.x + x, ORIGIN.y + y, UPSTAIRS) }
      .filter { walk.surfaceAt(it) == UPSTAIRS }
  }

  private fun walkQuery(index: StructureCellIndex): LocalWalkQuery {
    val derived = DerivedStore(
      voxels = { if (it == ground.chunk) ground else VoxelChunk(it, world.chunkSize, world.chunkHeight) },
      agent = AgentProfile.forMaxSlope(world.voxelSize, 60.0),
      structures = index::cellsOf
    )
    derived.track(ground.chunk)
    derived.rebuildAll()

    val service = mockk<ChunkService> {
      every { isReady } returns true
      every { config } returns world
      every { derived() } returns derived
      every { normalise(any()) } answers { firstArg() }
    }

    return Remembered(ChunkWalkQuery(service)) { clearMocks(service, answers = false) }
  }

  /**
   * Asks [walk] each question once and calls [forgetCalls] after it: the mock under it records every call, and the
   * searches of all houses would fill the heap.
   */
  private class Remembered(private val walk: LocalWalkQuery, private val forgetCalls: () -> Unit) : LocalWalkQuery {

    private val steps = HashMap<Pair<Vec3L, Vec3L>, Boolean>()
    private val surfaces = HashMap<Vec3L, Long?>()

    override fun canStep(from: Vec3L, to: Vec3L): Boolean {
      return steps.getOrPut(from to to) { walk.canStep(from, to).also { forgetCalls() } }
    }

    override fun surfaceAt(position: Vec3L): Long? {
      if (position !in surfaces) surfaces[position] = walk.surfaceAt(position).also { forgetCalls() }

      return surfaces[position]
    }

    override fun isResident(position: Vec3L): Boolean {
      return walk.isResident(position).also { forgetCalls() }
    }
  }

  private companion object {
    const val HOUSE = 2
    const val STOREY = 3L
    const val BODY_HEIGHT = 2

    val ORIGIN = Vec3L(6, 6, 1)

    /** The upper floor stands at 4.5, rounded. */
    const val UPSTAIRS = 5L
  }
}
