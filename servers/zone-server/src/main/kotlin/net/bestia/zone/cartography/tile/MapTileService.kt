package net.bestia.zone.cartography.tile

import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PreDestroy
import net.bestia.worldgen.bio.Biome
import net.bestia.worldgen.vector.Aabb
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.cartography.habitat.HabitatLayer
import net.bestia.worldgen.vector.PointMarker
import net.bestia.zone.cartography.CartographyConfig
import net.bestia.zone.cartography.chart.ChartService
import net.bestia.zone.cartography.chart.ChartsChangedEvent
import net.bestia.zone.cartography.coverage.AreaCoverage
import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.cartography.poi.MapPoi
import net.bestia.zone.cartography.poi.MapPoiIndex
import net.bestia.zone.cartography.render.MapVisibility
import net.bestia.zone.cartography.render.PlaceNames
import net.bestia.zone.cartography.render.PlaceNames.visibleTo
import net.bestia.zone.cartography.render.TileInputs
import net.bestia.zone.spawn.ecs.WildSpawnerService
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Service
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

/**
 * Answers "what may this master see of this tile", and produces the bytes.
 *
 * ### The three answers are three different amounts of work
 *
 * A tile whose surroundings are completely charted is the **base** tile: the same bytes for everyone, straight
 * off disk, and cacheable forever because nothing about it depends on who asked. A tile with no charted ground
 * in it is **absent** - never rendered, so not even its size leaks. Everything between is **masked**, keyed by a
 * digest of only the coverage bits inside that tile, so two players on the same frontier share one render.
 *
 * The completeness test asks about [FogMask.clearingArea] rather than the tile's own bounds, which is not a
 * detail: coverage stopping exactly on a tile edge still fringes *inside* that tile, so the narrower test would
 * serve it unmasked against a neighbour showing a fade.
 *
 * ### Rendering is bounded and never on the tick thread
 *
 * Tiles are rendered on a small [TileRenderPool] rather than on whichever servlet thread asked, so a burst of
 * requests cannot turn into a burst of concurrent renders - each of which holds a sampled raster and its own
 * chunk-height caches, making the ceiling memory rather than cores. Nothing here touches the ECS: the layers are
 * plain arrays, the feature store is frozen after generation, and `ChunkHeightSampler` documents itself as
 * stateless. `world/stream/ChunkService` is the thing it must never reach, and does not.
 */
@Service
class MapTileService(
  private val worldService: WorldService,
  private val chartService: ChartService,
  private val config: CartographyConfig,
  private val pois: MapPoiIndex,
  private val wildSpawner: WildSpawnerService,
) {

  /** A tile ready to send, and how the client is allowed to cache it. */
  data class Tile(val bytes: ByteArray, val etag: String, val shared: Boolean) {
    override fun equals(other: Any?): Boolean {
      if (this === other) return true
      if (javaClass != other?.javaClass) return false

      other as Tile

      if (shared != other.shared) return false
      if (!bytes.contentEquals(other.bytes)) return false
      if (etag != other.etag) return false

      return true
    }

    override fun hashCode(): Int {
      var result = shared.hashCode()
      result = 31 * result + bytes.contentHashCode()
      result = 31 * result + etag.hashCode()
      return result
    }
  }

  /**
   * One place worth a name, in world metres.
   *
   * [name] is a **generated** string and is therefore English by construction: it is built from a per-world
   * seed, so it can never pass through Godot's build-time `tr()` tables. `place_component_smsg.proto` makes
   * the same argument at length about the same kind of string.
   *
   * [poi] is the opposite case and is why it is a separate field rather than folded into [name]. The landmark
   * kinds are a closed, hand-authored list, so a client can translate them - but only if it is told *which*
   * kind rather than being handed `PoiKind.label` already rendered into English. Sending the enum name is what
   * keeps that door open. [kind] serves the same purpose for a site with no name of its own.
   */
  data class Place(
    val id: Long,
    val kind: String,
    val x: Double,
    val y: Double,
    val name: String?,
    val tier: String?,
    val poi: String?
  )

  /** The places in one tile, and how the client is allowed to cache them. Mirrors [Tile]. */
  data class Places(val places: List<Place>, val etag: String, val shared: Boolean)

  /** The services in one tile. Never shared and never immutable - see [services]. */
  data class Services(val services: List<MapPoi>, val etag: String)

  private val pool = TileRenderPool(
    threads = RENDER_THREADS,
    queueCapacity = RENDER_QUEUE_CAPACITY,
    rendersPerMaster = RENDERS_PER_MASTER,
    timeoutMillis = TimeUnit.SECONDS.toMillis(RENDER_TIMEOUT_SECONDS)
  )

  private val renderers = ThreadLocal.withInitial { TileRenderer(resources.inputs) }

  val queuedRenders: Int
    get() {
      return pool.queuedRenders
    }

  /** Masked tiles, keyed by tile and coverage digest. Bounded by count; a tile is tens of kilobytes. */
  private val masked = ConcurrentHashMap<String, ByteArray>()

  /** Habitat tiles, keyed like [masked] with the species in front. */
  private val habitatTiles = ConcurrentHashMap<String, ByteArray>()

  /** One per species asked about, built on first use: the den list is only walked once per species. */
  private val habitatLayers = ConcurrentHashMap<Long, HabitatLayer>()

  /**
   * The coverage a master can see, remembered briefly.
   *
   * Expired on a timer *and* dropped on [ChartsChangedEvent], which is the pairing rather than a belt and
   * braces. `ChartService` sees minting, merging and copying but not a chart dropped, looted or eventually
   * traded - so invalidation alone would have some of its invalidation points while looking like it had all of
   * them, and the timer is what keeps the staleness bounded for the ones it cannot see.
   *
   * The event is what surveying needs, because a stale answer there is not merely late. An uncharted tile is a
   * 404 and the client remembers a 404 for as long as it holds the same charts - and it drops that memory the
   * instant its inventory shows the new chart, which is *before* [COVERAGE_TTL_MILLIS] is up. So every tile it
   * asked for in that window was told, permanently, that its owner had charted none of that ground: survey,
   * open the map, and the zoom level you were looking at is fog for the rest of the session.
   */
  private val coverageCache = ConcurrentHashMap<Long, CachedCoverage>()

  private class CachedCoverage(val coverage: Coverage, val expiresAtNanos: Long)

  /** Built on first use rather than at construction: the world is not generated until `WorldService.load`. */
  private val resources: Resources by lazy {
    val generated = worldService.generated
    val key = MapWorldKey.of(generated)

    val width = generated.config.widthMetres
    val height = generated.config.heightMetres

    LOG.info { "Map tiles for world key $key under ${File(config.cacheDir, key.value).absolutePath}" }
    Resources(
      inputs = TileInputs.of(generated),
      key = key,
      store = TileStore(File(config.cacheDir), key),
      // The longer edge: a world taller than it is wide still needs a level its whole map fits inside.
      levels = MapLevels.of(config.levels, TileId.topLevel(maxOf(width, height))),
      widthMetres = width,
      heightMetres = height
    )
  }

  private class Resources(
    val inputs: TileInputs,
    val key: MapWorldKey,
    val store: TileStore,
    val levels: MapLevels,
    val widthMetres: Double,
    val heightMetres: Double
  )

  /** World geometry and the cache key a client needs before it can ask for anything. */
  fun meta(): Map<String, Any> {
    val config = worldService.config

    return mapOf(
      "worldMapVersion" to resources.key.value,
      "tileSize" to TileId.TILE_PIXELS,
      "minLevel" to resources.levels.finest,
      "maxLevel" to resources.levels.coarsest,
      "levels" to resources.levels.served,
      "worldWidthMetres" to config.widthMetres,
      "worldHeightMetres" to config.heightMetres,
      "metresPerVoxel" to config.voxelSize
    )
  }

  /**
   * The tile, or null when the master has charted nothing in it.
   *
   * @throws IllegalArgumentException for a level outside the pyramid, which is a malformed request rather than
   *   an empty answer
   */
  fun tile(masterId: Long, id: TileId): Tile? {
    requireServed(id)

    if (!holdsTile(id)) return null

    val coverage = coverageFor(masterId)

    if (coverage.coverageOf(FogMask.clearingArea(id)) == AreaCoverage.Full) {
      return Tile(base(masterId, id), etag = "\"${resources.key}-${id.path()}\"", shared = true)
    }

    if (coverage.coverageOf(id.bounds) == AreaCoverage.None) return null

    // Digested over the ground the mask *reads*, never over the tile alone, and the two are genuinely
    // different questions. The tile's own cells can be complete while the falloff margin around them is not -
    // which is the whole ring just inside a chart's edge - and asking there for a digest that only a partly
    // charted area has produces no answer at all. It is also the honest cache key: the fringe is built from
    // the neighbouring cells, so two chart sets that agree inside the tile and differ just outside it draw
    // different tiles and must not share one.
    val digest = when (val around = coverage.coverageOf(FogMask.readArea(id))) {
      is AreaCoverage.Partial -> around.digest
      // Unreachable in both directions - `readArea` contains the area found not to be `Full` above, and
      // contains a tile found not to be `None`. Answered rather than thrown, so that if either area is ever
      // reshaped the cost is a cache that collides instead of a request that fails.
      else -> UNKEYED_DIGEST
    }

    // The mask's revision is part of the key, and so of the ETag: the digest names the charts, not how they are drawn.
    val cacheKey = "${id.path()}#${FogMask.REVISION}.$digest"
    masked[cacheKey]?.let { return Tile(it, etag = "\"${resources.key}-$cacheKey\"", shared = false) }

    val mask = FogMask.forTile(id, coverage)
    // Reachable despite the None check above: that test is exact on cells, and this one accounts for the
    // fringe swallowing a lone charted cell after quantisation.
    if (mask.isFullyHidden) return null

    val bytes = pool.render(masterId) { renderers.get().encode(baseImage(id), mask) }
    if (masked.size < MAX_MASKED_TILES) masked[cacheKey] = bytes

    return Tile(bytes, etag = "\"${resources.key}-$cacheKey\"", shared = false)
  }

  /**
   * Where [species] lives inside a tile, masked to the master's charts, or null when the master has charted
   * nothing in it. Whether the master may see this species' habitat at all is the caller's question.
   *
   * @throws IllegalArgumentException for a level outside the pyramid
   */
  fun habitat(masterId: Long, species: Bestia, id: TileId): Tile? {
    requireServed(id)

    if (!holdsTile(id)) return null

    val coverage = coverageFor(masterId)
    val wholly = coverage.coverageOf(FogMask.clearingArea(id)) == AreaCoverage.Full
    if (!wholly && coverage.coverageOf(id.bounds) == AreaCoverage.None) return null

    val digest = (coverage.coverageOf(FogMask.readArea(id)) as? AreaCoverage.Partial)?.digest ?: UNKEYED_DIGEST
    val fog = if (wholly) "" else "#${FogMask.REVISION}.$digest"
    val cacheKey = "h${species.id}.${HabitatLayer.REVISION}.${species.habitat.hashCode()}/${id.path()}$fog"
    val etag = "\"${resources.key}-$cacheKey\""
    habitatTiles[cacheKey]?.let { return Tile(it, etag, shared = wholly) }

    val mask = if (wholly) null else FogMask.forTile(id, coverage)
    if (mask?.isFullyHidden == true) return null

    val layer = habitatLayers.computeIfAbsent(species.id) { habitatLayerOf(species) }
    val bytes = pool.render(masterId) {
      val image = layer.render(id)
      val out = ByteArrayOutputStream()
      ImageIO.write(mask?.applyToOverlay(image) ?: image, "png", out)
      out.toByteArray()
    }
    if (habitatTiles.size < MAX_MASKED_TILES) habitatTiles[cacheKey] = bytes

    return Tile(bytes, etag, shared = wholly)
  }

  private fun habitatLayerOf(species: Bestia): HabitatLayer {
    val metresPerVoxel = worldService.config.voxelSize
    val seed = resources.inputs.seed
    val hazeCentres = wildSpawner.dens
      .filter { it.bestiaId == species.id }
      .map { den ->
        HabitatLayer.hazeCentre(
          seed,
          den.identity.featureId,
          species.id,
          den.position.x * metresPerVoxel,
          den.position.y * metresPerVoxel
        )
      }

    return HabitatLayer(resources.inputs.biome, habitatOf(species), hazeCentres)
  }

  private fun habitatOf(species: Bestia): Set<Biome> {
    return species.habitat.split(',').filter { it.isNotEmpty() }.mapTo(HashSet()) { Biome.valueOf(it) }
  }

  /**
   * The named places inside a tile, or null when the master has charted nothing in it.
   *
   * ### Why this is a second request and not part of the tile
   *
   * A served tile already carries every symbol - `PlaceInk` draws them - but deliberately no labels, because
   * `TileInputs.labels` is false for anything but the offline atlas: the client has the font, the locale and
   * the zoom, and a name baked into a PNG has none of them. So the imagery and the words are two answers to
   * two questions, and this is the second one. The client draws these over the symbols the tile already has;
   * it must not draw symbols of its own, or every town is marked twice.
   *
   * ### The fog test is per point, not per area
   *
   * [tile] asks about [FogMask.clearingArea] because a mask fringes *inward* from the tile edge, so coverage
   * stopping on that edge still changes pixels inside it. A place has no fringe: it is at one coordinate and
   * the only question is whether that coordinate is charted. So the area tests here are the tile's own bounds
   * and the per-place test is [Coverage.contains], which is exact.
   *
   * That makes `shared` a slightly different question from the one [tile] asks, and legitimately so - a tile
   * whose own cells are all charted can still need a mask for its margin while every place in it is visible
   * to everyone. Both answers are correct for what they key.
   *
   * @throws IllegalArgumentException for a level outside the pyramid, which is a malformed request rather than
   *   an empty answer
   */
  fun places(masterId: Long, id: TileId): Places? {
    requireServed(id)

    if (!holdsTile(id)) return null

    val coverage = coverageFor(masterId)

    val (shared, digest) = when (val over = coverage.coverageOf(id.bounds)) {
      AreaCoverage.None -> return null
      AreaCoverage.Full -> true to UNKEYED_DIGEST
      is AreaCoverage.Partial -> false to over.digest
    }

    val suffix = if (shared) id.path() else "${id.path()}#$digest"

    return Places(
      places = placesIn(id, coverage, shared),
      etag = "\"${resources.key}-p-$suffix\"",
      shared = shared
    )
  }

  /**
   * The services inside a tile - shops, inns, ward stones - or null when the master has charted nothing in it.
   *
   * ### Why this is not part of [places]
   *
   * A place is the generator's and stays put, so a wholly charted tile's places are `immutable`. A service can
   * be knocked down, and the map shows the world as it is: [MapPoiIndex] knows what still stands, and its
   * [MapPoiIndex.revision] is in the ETag. So these are always revalidated, and the answer is a 304 until
   * something in the world changed or the asker's charts did.
   *
   * The fog test is [places]' own - the tile's bounds, then [Coverage.contains] per point - and so is the 404.
   * Below the zoom a glyph per shop has room for, only the landmarks are listed, such as Strongholds: the tile is
   * charted, there is just no room for shops at that scale.
   *
   * @throws IllegalArgumentException for a level outside the pyramid, which is a malformed request rather than
   *   an empty answer
   */
  fun services(masterId: Long, id: TileId): Services? {
    requireServed(id)

    if (!holdsTile(id)) return null

    val coverage = coverageFor(masterId)

    val (wholly, digest) = when (val over = coverage.coverageOf(id.bounds)) {
      AreaCoverage.None -> return null
      AreaCoverage.Full -> true to UNKEYED_DIGEST
      is AreaCoverage.Partial -> false to over.digest
    }

    // Read before the list, never after: an ETag naming an older state than its body only costs the client one
    // more download, while one naming a newer state would pin a stale body behind a 304 indefinitely.
    val revision = pois.revision

    // Further out than a glyph per shop has room for, only the landmarks are listed.
    val listsEveryKind = MapVisibility.draws(FeatureKind.BUSINESS, id.metresPerPixel)
    val services = pois.liveIn(id.bounds)
      .filter { listsEveryKind || it.kind.isLandmark }
      .filter { wholly || coverage.contains(it.x, it.y) }

    val suffix = if (wholly) id.path() else "${id.path()}#$digest"
    return Services(services, etag = "\"${resources.key}-s-$suffix-r$revision\"")
  }

  fun chartedBlockKeys(masterId: Long): Set<Long> {
    return coverageFor(masterId).chartedBlockKeys()
  }

  /**
   * The named places whose names start with or contain [text], among those [masterId] has charted: names that
   * start with it first, then shorter names. Empty for a [text] too short to mean anything.
   *
   * Not gated on zoom, unlike [places]: a search is for finding a hamlet that is too small to label at the zoom
   * the player is looking at.
   */
  fun find(masterId: Long, text: String, limit: Int): List<Place> {
    val wanted = text.trim()
    if (wanted.length < MIN_FIND_LENGTH) return emptyList()

    val coverage = coverageFor(masterId)

    return namedPlaces
      .filter { (name, place) -> name.contains(wanted, ignoreCase = true) && coverage.contains(place.x, place.y) }
      .sortedWith(compareBy({ !it.first.startsWith(wanted, ignoreCase = true) }, { it.first.length }, { it.second.id }))
      .take(limit)
      .map { it.second }
  }

  /** A place, and the services standing in it as the world now is. */
  data class PlaceDetail(val place: Place, val services: List<MapPoi>)

  /**
   * The named place [placeId] and its standing services the master has charted, or null when the master has not
   * charted the place itself. Not gated on zoom: it is what a click on a town asks, at whatever scale the town was.
   */
  fun placeDetail(masterId: Long, placeId: Long): PlaceDetail? {
    val place = namedPlaces.firstOrNull { it.second.id == placeId }?.second ?: return null
    val coverage = coverageFor(masterId)
    if (!coverage.contains(place.x, place.y)) return null

    val around = Aabb(place.x - SERVICE_REACH_METRES, place.y - SERVICE_REACH_METRES,
      place.x + SERVICE_REACH_METRES, place.y + SERVICE_REACH_METRES)
    val services = pois.liveIn(around)
      .filter { it.settlement == place.name && coverage.contains(it.x, it.y) }
      .sortedWith(compareBy({ it.kind.ordinal }, { it.business.orEmpty() }))
    return PlaceDetail(place, services)
  }

  /** Every place with a generated name, whatever the zoom; what [find] searches. The world never changes them. */
  private val namedPlaces: List<Pair<String, Place>> by lazy {
    val chronicle = resources.inputs.chronicle
    val world = Aabb(0.0, 0.0, resources.widthMetres, resources.heightMetres)

    resources.inputs.featuresIn(world).mapNotNull { feature ->
      if (feature !is PointMarker || !MapVisibility.of(feature.kind).isPlace) return@mapNotNull null

      val tier = if (feature.kind == FeatureKind.SETTLEMENT) {
        PlaceNames.tierOf(feature)?.takeIf { PlaceNames.wasFounded(chronicle, feature) } ?: return@mapNotNull null
      } else {
        null
      }
      val name = PlaceNames.nameOf(chronicle, feature) ?: return@mapNotNull null

      name to Place(feature.id.value, feature.kind.name, feature.position.x, feature.position.y, name, tier?.name,
        PlaceNames.poiKindOf(feature)?.name)
    }
  }

  /**
   * Every place in the tile the asker may know about, at this zoom.
   *
   * Three gates, and they are not interchangeable. [MapVisibility.draws] is the **disclosure** rule - its
   * exhaustive `when` with no `else` is what stops an ore body or a creature den reaching a client because
   * somebody added a feature kind and the drawing code had a sensible default - and the coverage test is the
   * **fog** rule. [MapVisibility.isPlace] is the third: a bridge and a street are drawn by `RouteInk` and
   * `PlanStyle` as parts of a way, and a way is not something with a name, so listing one here asks the
   * client to label a thing that has nothing to be called. A place has to pass all three.
   *
   * The zoom gates are `PlaceInk`'s own, so a label is drawn exactly where its symbol is and never floats
   * over ground with no mark under it. [PlaceNames.wasFounded] is there for the same reason: `PlaceInk`
   * stopped marking a site nobody settled, so listing one would put a name over bare ground.
   */
  private fun placesIn(id: TileId, coverage: Coverage, shared: Boolean): List<Place> {
    val places = ArrayList<Place>()
    val chronicle = resources.inputs.chronicle

    for (feature in resources.inputs.featuresIn(id.bounds)) {
      if (feature !is PointMarker) continue
      if (!MapVisibility.draws(feature.kind, id.metresPerPixel)) continue
      if (!MapVisibility.of(feature.kind).isPlace) continue

      val position = feature.position
      // Skipped for a wholly charted tile: the answer is known, and `contains` is a lattice lookup per place.
      if (!shared && !coverage.contains(position.x, position.y)) continue

      val tier = if (feature.kind == FeatureKind.SETTLEMENT) {
        PlaceNames.tierOf(feature)?.takeIf { PlaceNames.wasFounded(chronicle, feature) } ?: continue
      } else {
        null
      }

      if (tier != null && id.metresPerPixel > tier.visibleTo) continue

      places += Place(
        id = feature.id.value,
        kind = feature.kind.name,
        x = position.x,
        y = position.y,
        name = PlaceNames.nameOf(chronicle, feature),
        tier = tier?.name,
        poi = PlaceNames.poiKindOf(feature)?.name
      )
    }

    return places
  }

  private fun requireServed(id: TileId) {
    require(resources.levels.serves(id.level)) {
      "Level ${id.level} is not one of the map's levels ${resources.levels.served}"
    }
  }

  /**
   * Whether the world has this tile at all.
   *
   * A decision rather than a formality, because the world wraps and the two halves of the map disagree about
   * that. [net.bestia.zone.cartography.coverage.SurveyGrid] folds an out-of-world cell back onto a real one,
   * so the coverage of the tile one world-width east *is* the coverage of this one - but `TerrainRaster` does
   * not wrap and answers NaN out there. Serving those tiles therefore hands back blank parchment carrying a
   * true fog mask: the imagery is of nowhere, and the shape cut out of it still says where the player has
   * charted. Answering 404 is also what stops the map drawing the world over and over at the coarse levels,
   * where a panel is several world-widths across.
   */
  private fun holdsTile(id: TileId): Boolean =
    id.tx in 0 until TileId.tilesAcross(resources.widthMetres, id.level) &&
        id.ty in 0 until TileId.tilesAcross(resources.heightMetres, id.level)

  /** Every base tile of every served level, the coarsest level first: those are few and seen first. */
  fun baseTiles(): Sequence<TileId> {
    val world = Aabb(0.0, 0.0, resources.widthMetres - EDGE_METRES, resources.heightMetres - EDGE_METRES)

    return resources.levels.served.asReversed().asSequence().flatMap { TileId.covering(it, world).asSequence() }
  }

  fun baseTileCount(): Long {
    return resources.levels.served.sumOf {
      TileId.tilesAcross(resources.widthMetres, it) * TileId.tilesAcross(resources.heightMetres, it)
    }
  }

  /**
   * Renders [id]'s base tile into the store, unless it is there. True when it rendered.
   *
   * On the caller's thread and not on the pool: the pool is what answers players, and a prerender that filled
   * its queue would turn every map request into "busy".
   */
  fun bake(id: TileId): Boolean {
    if (resources.store.has(id)) return false

    resources.store.write(id, renderers.get().encode(id))
    return true
  }

  /** Base bytes from the on-disk cache, rendering into it on a miss. */
  private fun base(masterId: Long, id: TileId): ByteArray {
    resources.store.read(id)?.let { return it }

    val bytes = pool.render(masterId) { renderers.get().encode(id) }
    resources.store.write(id, bytes)
    return bytes
  }

  /**
   * The same base tile as an image, for a mask to be laid over.
   *
   * A masked tile is the base tile plus an alpha channel, so rendering one from scratch was paying a full
   * style pass for a picture the cache very often already held - and paying it again on the next request for
   * the same ground under a different chart set. Worse, it meant `mapBake` was dead weight for exactly the
   * players who need it most: a tile is only served unmasked once its *surroundings* are completely charted,
   * so until then every request re-drew ground that was already on disk.
   *
   * Decoding cannot drift from rendering. The stored bytes are PNG, which is lossless, and they were written
   * from [TileRenderer.draw] - already quantised - so laying a mask over them gives the identical result.
   *
   * Rendered tiles are written on the way past for the same reason [base] writes them: the base is what every
   * *other* chart set masks too, so paying for it once here is what stops the next frontier tile paying again.
   */
  private fun baseImage(id: TileId): BufferedImage {
    val renderer = renderers.get()

    resources.store.read(id)?.let { bytes ->
      try {
        ImageIO.read(ByteArrayInputStream(bytes))?.let { return it }
        LOG.warn { "Cached tile $id decoded to nothing, re-rendering it" }
      } catch (e: IOException) {
        // A cache is allowed to fail; re-rendering loses time and nothing else.
        LOG.warn(e) { "Cached tile $id could not be decoded, re-rendering it" }
      }
    }

    val image = renderer.draw(id)
    resources.store.write(id, renderer.encode(image, mask = null))
    return image
  }

  private fun coverageFor(masterId: Long): Coverage {
    val now = System.nanoTime()
    coverageCache[masterId]?.let { if (it.expiresAtNanos > now) return it.coverage }

    val coverage = chartService.inventoryCoverage(masterId)
    coverageCache[masterId] = CachedCoverage(
      coverage,
      now + TimeUnit.MILLISECONDS.toNanos(COVERAGE_TTL_MILLIS)
    )

    // Cheap sweep rather than a scheduled one: the map is the only thing that puts entries here, and a player
    // who stops looking at it stops being swept - which is fine, the entries are small and idempotent.
    if (coverageCache.size > MAX_CACHED_COVERAGES) {
      coverageCache.entries.removeIf { it.value.expiresAtNanos <= now }
    }

    return coverage
  }

  /**
   * Forgets what a master had charted, so the next tile re-reads it.
   *
   * After the commit, not on publication: the eviction has to outlive the write it answers to, and a request
   * already in flight for the same master would otherwise re-fill the cache from the uncommitted state and put
   * the staleness straight back. [TransactionalEventListener] drops an event published with no transaction
   * around it, hence the fallback - a caller that wrote a chart outside one still gets the eviction.
   */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  fun onChartsChanged(event: ChartsChangedEvent) {
    coverageCache.remove(event.masterId)
  }

  @PreDestroy
  fun shutdown() {
    pool.close()
  }

  private companion object {

    private val LOG = KotlinLogging.logger { }

    /** Memory rather than cores is the ceiling: every worker holds its own raster and chunk-height caches. */
    val RENDER_THREADS = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)

    /** A few screens of tiles waiting. Beyond that a request is refused rather than held on a servlet thread. */
    const val RENDER_QUEUE_CAPACITY = 32

    /** About one screen's row of tiles at once, so one client cannot fill the queue on its own. */
    const val RENDERS_PER_MASTER = 6

    /**
     * How long a master's charted area is reused for.
     *
     * Two seconds: long enough that opening the map is one query rather than twenty, short enough that a player
     * who surveys and then looks at their map sees the new ground on their second glance at worst.
     */
    const val COVERAGE_TTL_MILLIS = 2_000L

    /** Well past a full screen of tiles for every frontier being explored on a small server. */
    const val MAX_MASKED_TILES = 2_000

    const val MAX_CACHED_COVERAGES = 500

    /**
     * How long one tile may take before the request is answered as retryable rather than waited on any longer.
     *
     * Far above what a render actually costs: `mapBake` measures Genesis at a few milliseconds a tile even at
     * L0, where the detail heightfield is sampled per pixel. Reaching this therefore means the pool is starved
     * or wedged, not that the tile is expensive - so it is deliberately generous, and the price of being wrong
     * about that is one tile the client asks for again a moment later.
     */
    const val RENDER_TIMEOUT_SECONDS = 30L

    /** Keeps a world that ends exactly on a tile edge from counting the empty tile past it. */
    const val EDGE_METRES = 1e-6

    /** Stands in for a coverage digest in the case that cannot arise. See its only use. */
    const val UNKEYED_DIGEST = 0L

    /** Shorter than this, a search matches half the world. */
    const val MIN_FIND_LENGTH = 2

    /** Wider than a city's footprint, so every service a settlement has is inside it. */
    const val SERVICE_REACH_METRES = 2_000.0
  }
}
