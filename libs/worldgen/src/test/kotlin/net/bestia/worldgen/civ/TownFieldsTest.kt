package net.bestia.worldgen.civ

import net.bestia.worldgen.core.GenRng
import net.bestia.worldgen.vector.AreaFeature
import net.bestia.worldgen.vector.ConvexPolygons
import net.bestia.worldgen.vector.FeatureId
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.Polyline
import net.bestia.worldgen.vector.Vec2d
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The worked ground around a settlement.
 *
 * What has to hold is that a field is outside the built edge, that it is on ground the settlement could
 * actually work, and that neighbouring fields do not share a furrow bearing - the last being the whole reason
 * the bearing is stored rather than derived from the settlement.
 */
class TownFieldsTest {

  private val centre = Vec2d(10_000.0, 10_000.0)
  private val params = TownParams()

  private fun roll(seed: Long): (Long, Long) -> Double {
    return townRoll(GenRng.hashString("fields-$seed"), 0)
  }

  private fun frame(
    radius: Double,
    seed: Long,
    buildable: (Vec2d) -> Boolean = { true },
    groundAt: (Vec2d) -> Double = { 100.0 }
  ): TownFrame {
    return TownFrame(
      centre = centre,
      builtRadius = radius,
      boundary = TownBoundary.of(
        centre = centre,
        builtRadius = radius,
        axis = Vec2d(1.0, 0.0),
        aspect = TownBoundary.aspectOf(roll(seed), params.streets),
        seed = seed,
        params = params.streets
      ),
      groundAt = groundAt,
      buildable = buildable,
      approaches = emptyList()
    )
  }

  private fun fields(
    radius: Double = 180.0,
    wanted: Double = 90_000.0,
    seed: Long = 1L,
    buildings: List<Building> = emptyList(),
    roads: List<Polyline> = emptyList(),
    buildable: (Vec2d) -> Boolean = { true },
    groundAt: (Vec2d) -> Double = { 100.0 },
    canopy: (Vec2d) -> Double = { 0.0 },
    dry: (Vec2d) -> Boolean = { true }
  ): List<AreaFeature> {
    return laid(radius, wanted, seed, buildings, roads, buildable, groundAt, canopy, dry).fields.filterIsInstance<AreaFeature>()
  }

  private fun laid(
    radius: Double = 180.0,
    wanted: Double = 90_000.0,
    seed: Long = 1L,
    buildings: List<Building> = emptyList(),
    roads: List<Polyline> = emptyList(),
    buildable: (Vec2d) -> Boolean = { true },
    groundAt: (Vec2d) -> Double = { 100.0 },
    canopy: (Vec2d) -> Double = { 0.0 },
    dry: (Vec2d) -> Boolean = { true }
  ): TownFields.Laid {
    var next = 0L
    val f = frame(radius, seed, buildable, groundAt)
    return TownFields.of(
      frame = f,
      built = f.boundary,
      reach = TownFields.reachFor(radius),
      wanted = wanted,
      channels = emptyList(),
      buildings = buildings,
      streets = emptyList(),
      lanes = emptyList(),
      roads = roads,
      sites = emptyList(),
      dry = dry,
      canopy = canopy,
      settlement = 3,
      roll = roll(seed),
      nextId = { FeatureId(++next) }
    )
  }

  @Test
  fun `a settlement gets fields, and they are fields`() {
    val fields = fields()
    assertTrue(fields.size >= 4, "a settlement of this size works several fields, got ${fields.size}")
    assertTrue(fields.all { it.kind == FeatureKind.FIELD })
    assertTrue(
      fields.all { it.attribute(FieldChannels.SETTLEMENT).toInt() == 3 },
      "every field names the settlement that works it"
    )
  }

  @Test
  fun `a coastal settlement sows nothing that reaches the sea, not even one corner or an edge`() {
    // The sea starts 120 m east of the centre, well inside the reach, so fields on that side would cross it.
    val coast = centre.x + 120.0
    val land = fields(dry = { it.x < coast })

    assertTrue(land.isNotEmpty(), "the landward side still has fields")
    for (field in land) {
      assertTrue(field.ring.vertices.all { it.x < coast }, "field ${field.id} has a corner in the sea")
    }
  }

  @Test
  fun `nothing is sown inside the built edge`() {
    val f = frame(180.0, 1L)
    for (field in fields()) {
      assertTrue(
        !f.boundary.contains(field.ring.centroid),
        "a field is centred inside the settlement at ${field.ring.centroid}"
      )
    }
  }

  @Test
  fun `the fields are not all ploughed one way`() {
    val bearings = fields().map { it.attribute(FieldChannels.BEARING) }
    assertTrue(bearings.size >= 4)
    // One bearing for every field is a texture, not a patchwork.
    val northSouth = bearings.count { abs(Math.sin(it)) > 0.7 }
    assertTrue(northSouth in 1 until bearings.size, "$northSouth of ${bearings.size} fields run north-south")
  }

  @Test
  fun `a field in open ground is a rectangle on the grid`() {
    val fields = fields()
    val square = fields.count { field ->
      val corners = field.ring.vertices
      corners.size == 4 && corners.indices.all { i ->
        val next = corners[(i + 1) % corners.size]
        abs(corners[i].x - next.x) < 1e-6 || abs(corners[i].y - next.y) < 1e-6
      }
    }
    // The rest were cut back from the settlement's edge, or lost a corner.
    assertTrue(square >= fields.size / 2, "only $square of ${fields.size} fields are rectangles on the grid")
  }

  @Test
  fun `no two fields in three are the same size`() {
    val fields = fields()
    val sizes = fields.map { Math.round(ConvexPolygons.area(it.ring.vertices) / 100.0) }.toSet()
    assertTrue(sizes.size * 3 >= fields.size * 2, "${fields.size} fields come in only ${sizes.size} sizes")
  }

  @Test
  fun `no field is a sliver or a scrap`() {
    // A road through the worked ground, so some plots are cut down to what is left beside it.
    val road = Polyline(listOf(Vec2d(centre.x - 1_000.0, centre.y + 250.0), Vec2d(centre.x + 1_000.0, centre.y - 150.0)))
    val fields = fields(wanted = 200_000.0, roads = listOf(road)) + fields(wanted = 200_000.0)

    assertTrue(fields.size >= 8, "too few fields to say anything, got ${fields.size}")
    for (field in fields) {
      val area = ConvexPolygons.area(field.ring.vertices)
      val length = ConvexPolygons.orientedExtent(field.ring.vertices)!!.halfAlong * 2.0
      assertTrue(area >= 2_500.0, "field ${field.id} is a scrap of ${area.toInt()} m2")
      assertTrue(area / length >= 28.0, "field ${field.id} is a sliver ${(area / length).toInt()} m across")
    }
  }

  @Test
  fun `the fields lie to a side of the town, not all round it`() {
    val fields = fields()
    val middle = Vec2d(fields.sumOf { it.ring.centroid.x } / fields.size, fields.sumOf { it.ring.centroid.y } / fields.size)
    assertTrue(middle.distanceTo(centre) > 90.0, "the fields are centred ${middle.distanceTo(centre)} m from the town")
  }

  @Test
  fun `the fields are on the level side`() {
    // A hillside east of the centre, level ground west of it.
    val fields = fields(wanted = 200_000.0, groundAt = { 100.0 + maxOf(0.0, it.x - centre.x) * 0.3 })
    val west = fields.count { it.ring.centroid.x < centre.x }
    assertTrue(west * 5 >= fields.size * 4, "only $west of ${fields.size} fields are on the level side")
  }

  @Test
  fun `the wood is ploughed last`() {
    // Closed wood north of the centre, open ground south of it.
    val fields = fields(wanted = 200_000.0, canopy = { if (it.y > centre.y) 0.6 else 0.0 })
    val open = fields.count { it.ring.centroid.y < centre.y }
    assertTrue(open * 5 >= fields.size * 4, "only $open of ${fields.size} fields are on the open side")
  }

  @Test
  fun `tracks run between the fields and stop at the built edge`() {
    val f = frame(180.0, 1L)
    val tracks = laid().tracks

    assertTrue(tracks.isNotEmpty(), "fields without a track cannot be reached")
    for (track in tracks) {
      assertTrue(track.points.none { f.boundary.contains(it) }, "a track runs into the settlement at ${track.points}")
    }
  }

  @Test
  fun `ground the settlement cannot work grows nothing`() {
    // Everything east of the centre is water, so no field may be centred there.
    val east = fields(buildable = { it.x < centre.x })
    assertTrue(east.isNotEmpty(), "the western half still grows something")
    assertTrue(
      east.all { it.ring.centroid.x < centre.x + params.lotDepth },
      "a field was sown on ground the settlement cannot work"
    )
  }

  @Test
  fun `a road runs between fields, never across one`() {
    // A trail straight through the middle of the worked ground, the way one leaves a village.
    val road = Polyline(listOf(Vec2d(centre.x + 30.0, centre.y - 1_000.0), Vec2d(centre.x + 30.0, centre.y + 1_000.0)))
    val fields = fields(roads = listOf(road))

    assertTrue(fields.size >= 4, "the road leaves room for fields, got ${fields.size}")
    for (field in fields) {
      val nearest = field.ring.vertices.minOf { abs(it.x - road.points[0].x) }
      val straddles = field.ring.vertices.any { it.x < road.points[0].x } && field.ring.vertices.any { it.x > road.points[0].x }
      assertTrue(!straddles && nearest >= ROAD_CLEARANCE, "field ${field.id} reaches ${"%.1f".format(nearest)} m from the road")
    }
  }

  @Test
  fun `a house keeps its yard`() {
    // A farmhouse standing out in the worked ground, beyond the built edge.
    val house = Building(
      centre = Vec2d(centre.x + 300.0, centre.y),
      bearing = Vec2d(1.0, 0.0),
      halfLength = 6.0,
      halfWidth = 4.0,
      function = BuildingFunction.FARM,
      storeys = 1,
      wall = WallMaterial.TIMBER,
      roof = RoofMaterial.THATCH,
      roofShape = RoofShape.GABLE,
      floorElevation = 100.0,
      grammarSeed = 0L,
      doorBearing = Vec2d(0.0, 1.0)
    )

    for (field in fields(buildings = listOf(house))) {
      assertTrue(
        ConvexPolygons.signedDistance(field.ring.vertices, house.centre) < -house.halfLength,
        "field ${field.id} runs up to the house"
      )
    }
  }

  @Test
  fun `the layout is a pure function of the seed`() {
    val once = fields(seed = 5L)
    val twice = fields(seed = 5L)
    assertEquals(once.size, twice.size)
    for (i in once.indices) {
      assertEquals(once[i].ring.centroid, twice[i].ring.centroid)
      assertEquals(once[i].attribute(FieldChannels.BEARING), twice[i].attribute(FieldChannels.BEARING))
    }
  }

  private companion object {
    /** The road's own keep and the hedge between, see `TownFields`. */
    const val ROAD_CLEARANCE = 10.0
  }
}
