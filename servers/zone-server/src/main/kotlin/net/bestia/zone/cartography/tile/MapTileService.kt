package net.bestia.zone.cartography.tile

import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PreDestroy
import net.bestia.worldgen.bio.Biome
import net.bestia.worldgen.vector.Aabb
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.cartography.CartographyConfig
import net.bestia.zone.cartography.chart.ChartedGround
import net.bestia.zone.cartography.coverage.AreaCoverage
import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.cartography.habitat.HabitatLayer
import net.bestia.zone.cartography.render.TileInputs
import net.bestia.zone.spawn.ecs.WildSpawnerService
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Service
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
 * The ETag follows from the charts alone, so a client whose copy is current is told so before anything is read
 * or drawn.
 *
 * ### Rendering is bounded and never on the tick thread
 *
 * Tiles are rendered on a small [TileRenderPool] rather than on whichever thread asked, so a burst of
 * requests cannot turn into a burst of concurrent renders - each of which holds a sampled raster and its own
 * chunk-height caches, making the ceiling memory rather than cores. Nothing here touches the ECS: the layers are
 * plain arrays, the feature store is frozen after generation, and `ChunkHeightSampler` documents itself as
 * stateless. `world/stream/ChunkService` is the thing it must never reach, and does not.
 */
@Service
class MapTileService(
  private val worldService: WorldService,
  private val charted: ChartedGround,
  private val config: CartographyConfig,
  private val wildSpawner: WildSpawnerService,
) {

  /** [shared] is the same picture for everyone, so it never changes. [bytes] is null when the asker's copy is current. */
  class Tile(val etag: String, val shared: Boolean, val bytes: ByteArray?)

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

  private val drawn = DrawnTiles(MAX_DRAWN_BYTES, pool)

  /** A tile's base is drawn under one of these, so two charts' views of the same cold ground draw it once. */
  private val baseLocks = Array(BASE_LOCKS) { Any() }

  /** One per species asked about, built on first use: the den list is only walked once per species. */
  private val habitatLayers = ConcurrentHashMap<Long, HabitatLayer>()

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

  /** Names the world and how it is drawn. Part of every ETag of the map. */
  val worldKey: String
    get() {
      return resources.key.value
    }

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
   * @throws TileRenderPool.Unavailable when it cannot be drawn now
   */
  fun tile(masterId: Long, id: TileId, ifNoneMatch: String? = null): Tile? {
    if (!holds(id)) return null

    val coverage = charted.of(masterId)
    val fog = fogOver(id, coverage) ?: return null
    val shared = fog == NO_FOG
    val etag = "\"$worldKey-${id.path()}$fog\""
    if (etag == ifNoneMatch) return Tile(etag, shared, bytes = null)

    val bytes = if (shared) {
      resources.store.read(id) ?: drawn.get(etag, masterId) { baseBytes(id) }
    } else {
      drawn.get(etag, masterId) { maskedBytes(id, coverage) }
    }
    return bytes?.let { Tile(etag, shared, it) }
  }

  /**
   * Where [species] lives inside a tile, masked to the master's charts, or null when the master has charted
   * nothing in it. Whether the master may see this species' habitat at all is the caller's question.
   *
   * @throws IllegalArgumentException for a level outside the pyramid
   * @throws TileRenderPool.Unavailable when it cannot be drawn now
   */
  fun habitat(masterId: Long, species: Bestia, id: TileId, ifNoneMatch: String? = null): Tile? {
    if (!holds(id)) return null

    val coverage = charted.of(masterId)
    val fog = fogOver(id, coverage) ?: return null
    val shared = fog == NO_FOG
    val layer = "h${species.id}.${HabitatLayer.REVISION}.${species.habitat.hashCode()}"
    val etag = "\"$worldKey-$layer/${id.path()}$fog\""
    if (etag == ifNoneMatch) return Tile(etag, shared, bytes = null)

    val bytes = drawn.get(etag, masterId) { habitatBytes(species, id, if (shared) null else coverage) }
    return bytes?.let { Tile(etag, shared, it) }
  }

  /** What the fog over [id] adds to an ETag: [NO_FOG] when there is none, null when nothing of the tile is charted. */
  private fun fogOver(id: TileId, coverage: Coverage): String? {
    if (coverage.coverageOf(FogMask.clearingArea(id)) == AreaCoverage.Full) return NO_FOG
    if (coverage.coverageOf(id.bounds) == AreaCoverage.None) return null

    // Of all the ground the mask reads: charts that differ only just outside the tile fade its edge differently.
    val around = coverage.coverageOf(FogMask.readArea(id)) as? AreaCoverage.Partial
    return "#${FogMask.REVISION}.${around?.digest ?: 0}"
  }

  /** Null when the fade swallows the little of the tile that is charted. */
  private fun maskedBytes(id: TileId, coverage: Coverage): ByteArray? {
    val mask = FogMask.forTile(id, coverage)
    if (mask.isFullyHidden) return null

    return renderers.get().encode(baseImage(id), mask)
  }

  /** [fog] is the coverage to mask the layer with, null to leave it whole. */
  private fun habitatBytes(species: Bestia, id: TileId, fog: Coverage?): ByteArray? {
    val mask = fog?.let { FogMask.forTile(id, it) }
    if (mask?.isFullyHidden == true) return null

    val image = habitatLayers.computeIfAbsent(species.id) { habitatLayerOf(species) }.render(id)
    val out = ByteArrayOutputStream()
    ImageIO.write(mask?.applyToOverlay(image) ?: image, "png", out)
    return out.toByteArray()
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
   * Whether the world has this tile at all.
   *
   * A decision rather than a formality, because the world wraps and the two halves of the map disagree about
   * that. [net.bestia.zone.cartography.coverage.SurveyGrid] folds an out-of-world cell back onto a real one,
   * so the coverage of the tile one world-width east *is* the coverage of this one - but `TerrainRaster` does
   * not wrap and answers NaN out there. Serving those tiles therefore hands back blank parchment carrying a
   * true fog mask: the imagery is of nowhere, and the shape cut out of it still says where the player has
   * charted. Answering 404 is also what stops the map drawing the world over and over at the coarse levels,
   * where a panel is several world-widths across.
   *
   * @throws IllegalArgumentException for a level the map does not serve
   */
  fun holds(id: TileId): Boolean {
    require(resources.levels.serves(id.level)) {
      "Level ${id.level} is not one of the map's levels ${resources.levels.served}"
    }

    return id.tx in 0 until TileId.tilesAcross(resources.widthMetres, id.level) &&
        id.ty in 0 until TileId.tilesAcross(resources.heightMetres, id.level)
  }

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

  private fun baseBytes(id: TileId): ByteArray {
    synchronized(baseLockOf(id)) {
      resources.store.read(id)?.let { return it }

      val bytes = renderers.get().encode(id)
      resources.store.write(id, bytes)
      return bytes
    }
  }

  /**
   * The same base tile as an image, for a mask to be laid over. Stored on the way past, because every other chart set
   * masks the same base. The stored PNG is lossless, so a mask over it gives what one over a fresh drawing would.
   */
  private fun baseImage(id: TileId): BufferedImage {
    synchronized(baseLockOf(id)) {
      storedImage(id)?.let { return it }

      val renderer = renderers.get()
      val image = renderer.draw(id)
      resources.store.write(id, renderer.encode(image, mask = null))
      return image
    }
  }

  private fun storedImage(id: TileId): BufferedImage? {
    val bytes = resources.store.read(id) ?: return null

    try {
      ImageIO.read(ByteArrayInputStream(bytes))?.let { return it }
      LOG.warn { "Cached tile $id decoded to nothing, re-rendering it" }
    } catch (e: IOException) {
      // A cache is allowed to fail; re-rendering loses time and nothing else.
      LOG.warn(e) { "Cached tile $id could not be decoded, re-rendering it" }
    }
    return null
  }

  private fun baseLockOf(id: TileId): Any {
    return baseLocks[Math.floorMod(id.hashCode(), BASE_LOCKS)]
  }

  @PreDestroy
  fun shutdown() {
    pool.close()
  }

  private companion object {

    private val LOG = KotlinLogging.logger { }

    /** Memory rather than cores is the ceiling: every worker holds its own raster and chunk-height caches. */
    val RENDER_THREADS = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)

    /** A few screens of tiles waiting. Beyond that a request is refused rather than held. */
    const val RENDER_QUEUE_CAPACITY = 32

    /** About one screen's row of tiles at once, so one client cannot fill the queue on its own. */
    const val RENDERS_PER_MASTER = 6

    /** Over a thousand tiles: a few screens for every frontier being explored on a small server. */
    const val MAX_DRAWN_BYTES = 64L * 1024 * 1024

    /** Far more than there are workers, so two tiles rarely share one. */
    const val BASE_LOCKS = 64

    const val NO_FOG = ""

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
  }
}
