package net.bestia.zone.world.stream

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.bio.Biome
import net.bestia.worldgen.core.ChunkColumnSource
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.ColumnHeights
import net.bestia.worldgen.core.NavGraph
import net.bestia.worldgen.core.WorldConfig
import net.bestia.worldgen.core.WorldWrap
import net.bestia.worldgen.derived.AgentProfile
import net.bestia.worldgen.derived.ChunkDelta
import net.bestia.worldgen.derived.ColumnSummary
import net.bestia.worldgen.derived.DerivedStore
import net.bestia.worldgen.derived.StructureCells
import net.bestia.worldgen.derived.VoxelEdit
import net.bestia.worldgen.store.BaseHash
import net.bestia.worldgen.store.ChunkCache
import net.bestia.worldgen.store.ChunkEdit
import net.bestia.worldgen.store.ChunkStore
import net.bestia.worldgen.store.MemoryBlobStore
import net.bestia.worldgen.voxel.BlockType
import net.bestia.worldgen.voxel.CarveBrush
import net.bestia.worldgen.voxel.CarveRules
import net.bestia.worldgen.voxel.ChunkMaterializer
import net.bestia.worldgen.voxel.Occupancy
import net.bestia.worldgen.voxel.RleCodec
import net.bestia.worldgen.voxel.VoxelChunk
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.stream.ChunkStreamMetrics.BaseSource
import org.springframework.stereotype.Service
import java.io.ByteArrayOutputStream
import java.util.Collections
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * The zone-server's view of the voxel world: the authoritative merged state, its derived structures, and the
 * encoded payloads the network layer sends.
 *
 * This is the piece `libs/worldgen/` was always missing a caller for. `ChunkStore.merged` is the only way to read
 * a chunk - there is no API handing out a base without its delta - so the view the client is shown and the
 * view line of sight and movement validation will be answered from are the same object by construction
 * rather than by discipline.
 *
 * ### Single threaded, and it has to be
 *
 * `ChunkStore`, `ChunkDelta` and `DerivedStore` are all documented as not thread safe: a chunk has one
 * owning node, and here that means one owning *thread*. Everything in this class runs on `zone-tick`. The
 * only work that leaves it is the Netty write, which takes an already-built buffer.
 *
 * ### Two caches, one behind the other
 *
 * [ChunkCache]'s hot tier holds *decoded* chunks, half a megabyte each, for the server's own voxel queries.
 * [encoded] holds *encoded and compressed* payloads, a few kilobytes each, for the wire. That is what makes
 * thirty players entering the same area cost one materialise, one encode and one deflate between them
 * instead of thirty of each.
 *
 * Revision 0 of a chunk is its generated base, and a base never changes within a world version. So the
 * revision-0 payload is also what the hot tier decodes on a miss ([loadBase]), instead of generating the
 * chunk again: 0.2 ms against 20.
 */
@Service
class ChunkService(
  private val worldService: WorldService,
  private val settings: ChunkStreamConfig,
  private val workers: ChunkWorkers = ChunkWorkers(settings),
  private val metrics: ChunkStreamMetrics = ChunkStreamMetrics(),
) {

  /**
   * One batch of edits applied to one chunk, waiting to be told to the clients that hold it.
   *
   * An empty [edits] with [fromRevision] equal to [toRevision] is not a no-op: it means this chunk's own
   * content did not change, but a neighbour's did, and this chunk's mesh reads into that neighbour's edge
   * voxels (the mesher's apron - see [MESH_APRON_LOW]/[MESH_APRON_HIGH]). A holder is told anyway, so it
   * re-meshes off the now-current neighbour instead of leaving a seam at the shared border.
   *
   * @property edits [VoxelEdit]s, sorted, coalesced - an index appears once, at the state it ended the tick in
   * @property baked the chunk outgrew its delta and was baked; its whole content was rewritten, so a patch
   *   describes it correctly but a subscriber that has fallen behind cannot be caught up from patches alone
   * @property whole [edits] do not describe the change; a holder needs the chunk itself. See [adopt].
   */
  data class ChunkChange(
    val chunk: ChunkPos,
    val edits: LongArray,
    val fromRevision: Int,
    val toRevision: Int,
    val baked: Boolean,
    val whole: Boolean = false,
  ) {
    override fun equals(other: Any?): Boolean {
      if (this === other) return true
      if (other !is ChunkChange) return false

      return chunk == other.chunk &&
          fromRevision == other.fromRevision &&
          toRevision == other.toRevision &&
          baked == other.baked &&
          whole == other.whole &&
          edits.contentEquals(other.edits)
    }

    override fun hashCode(): Int {
      var result = chunk.hashCode()
      result = 31 * result + edits.contentHashCode()
      result = 31 * result + fromRevision
      result = 31 * result + toRevision
      result = 31 * result + baked.hashCode()
      result = 31 * result + whole.hashCode()
      return result
    }
  }

  /**
   * One voxel a carve took, and what was there before it did.
   *
   * The prior block is reported because it cannot be recovered afterwards: a removal records how much is left,
   * not what it was, so once the delta is applied the only way back to "this was rich iron ore" is a second
   * read of the base. `OreBlocks.yieldOf` is the caller that needs it - it has existed since the ore palette
   * landed and has never had one.
   *
   * @property priorOccupancy and [remainingOccupancy] together give how much came out, which a yield that
   *   scales with volume will want. A voxel is exhausted when [remainingOccupancy] is zero, and that is the
   *   moment to hand over an item rather than fractions of one.
   *
   * Global voxel coordinates rather than chunk-local ones, because the caller that matters wants to put
   * something *in the world* - a collectable where the ore was - and would otherwise have to undo the
   * localisation this class just did.
   */
  data class CarvedVoxel(
    val chunk: ChunkPos,
    val voxelX: Long,
    val voxelY: Long,
    val voxelZ: Int,
    val priorBlock: BlockType,
    val priorOccupancy: Int,
    val remainingOccupancy: Int
  ) {
    /** Fraction of a whole voxel that came out, in `[0,1]`. */
    val volumeRemoved get() = (priorOccupancy - remainingOccupancy) / Occupancy.FULL.toDouble()

    /** True when nothing of this voxel is left, so whatever it was made of is now entirely in hand. */
    val exhausted get() = remainingOccupancy == Occupancy.EMPTY
  }

  /** What one brush actually did. Empty when the brush found nothing it was allowed to take. */
  data class CarveResult(
    val voxels: List<CarvedVoxel>,
    /** Chunks whose content changed, so a caller can tell how far a brush near a border reached. */
    val chunks: Set<ChunkPos>
  ) {
    val isEmpty get() = voxels.isEmpty()

    companion object {
      val NOTHING = CarveResult(emptyList(), emptySet())
    }
  }

  /** An encoded, possibly compressed chunk payload, ready to put on a socket. */
  class Encoded(
    val chunk: ChunkPos,
    val revision: Int,
    val compression: ChunkDataSMSG.Compression,
    val payload: ByteArray,
    val baseHash: Long,
    /** Size before compression, for logging and for the patch-versus-snapshot decision. */
    val encodedBytes: Int
  ) {

    /** The voxels this payload carries. Pure, so any thread may call it. */
    fun voxels(): VoxelChunk {
      val raw = when (compression) {
        ChunkDataSMSG.Compression.NONE -> payload
        ChunkDataSMSG.Compression.DEFLATE -> inflated()
      }
      return RleCodec.decode(chunk, raw)
    }

    private fun inflated(): ByteArray {
      val inflater = Inflater()
      try {
        inflater.setInput(payload)
        val raw = ByteArray(encodedBytes)
        var filled = 0
        while (filled < raw.size) {
          val n = inflater.inflate(raw, filled, raw.size - filled)
          check(n > 0) { "The payload of $chunk at revision $revision is truncated or corrupt" }
          filled += n
        }
        return raw
      } finally {
        inflater.end()
      }
    }
  }

  private class Lru<K, V>(private val capacity: Int) : LinkedHashMap<K, V>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > capacity
  }

  private val loading = lazy { build() }
  private val loaded by loading

  private class Loaded(
    val config: WorldConfig,
    val wrap: WorldWrap,
    val columns: ChunkColumnSource,
    val cache: ChunkCache,
    val store: ChunkStore,
    val derived: DerivedStore
  )

  /**
   * One edited chunk as it is saved and restored: its content beyond the generated base, and its revision.
   * Taken on the tick, so it can be written out on any thread.
   */
  data class SavedEdit(val chunk: ChunkPos, val revision: Int, val edit: ChunkEdit)

  /**
   * Whether the world is generated yet. Asked by systems, which may run before the boot runner that loads
   * the world: building the chunk store then would generate a whole world on the tick thread.
   */
  val isReady get() = worldService.isLoaded

  /** Revision of each chunk that has ever been edited. Absent means zero - untouched. */
  private val revisions = HashMap<ChunkPos, Int>()

  /**
   * Restored chunks without a walk table yet. Their turn comes when nothing else waits, so the ground around the first
   * players goes first. They do need one: a bestia at work in a mine has no other way to know its floor.
   */
  private val restoredGround = ArrayDeque<ChunkPos>()

  /** Chunks edited since the last [drainUnsaved]. */
  private val unsaved = LinkedHashSet<ChunkPos>()

  private val encoded = EncodedChunkCache(settings.encodedCacheSize.toBytes())

  /**
   * The *generated* vertical slabs per horizontal chunk column. See [surfaceSlabsOf] for why this cache is
   * load bearing.
   *
   * Keyed on `(x, y)` only, and never invalidated, because the heightfield and vector features it derives
   * from are immutable. Held far more generously than the chunk caches: an entry is a two- or three-element
   * array against half a megabyte for a decoded chunk, and a hit here is what keeps recomputing a manifest
   * off the tick thread's critical path.
   *
   * **Not the whole answer any more.** What a player has to be offered is wherever there is *content*, and a
   * carve creates content in a slab the heightfield never mentions - see [editedSlabs]. This cache holds the
   * half that genuinely cannot change; the edit half is layered over it on read.
   */
  private val slabs = Lru<Pair<Int, Int>, IntArray>(settings.slabCacheCapacity)

  /**
   * Slabs a column holds only because somebody dug into it, keyed the same way as [slabs].
   *
   * The heightfield cannot express a hole. A column's generated slab span is bounded by its own ground
   * height, so a shaft carved through the floor of the lowest slab that span mentions lands in a slab nobody
   * is ever offered - generated, cached, and never announced. The client cannot paper over it either:
   * `TerrainPatch.GatherStrip` extends the lowest voxel it actually holds downward rather than reading absent
   * terrain as air, and in a carved column that voxel *is* air, so the floor of the shaft has no sign change
   * to mesh and is drawn as nothing at all.
   *
   * Records `z - 1` alongside `z`, and that is not belt and braces. [ChunkCoords.offeredSlabs] pulls in a
   * floor neighbour only when it is itself in the surface set, and reads the kept set once without chasing
   * what it adds, so a shaft that bottoms out on a slab floor needs the slab beneath named outright. It is
   * conservative in the direction `GeneratedWorld.contentSlabsOf` already argues for: one empty chunk costs a
   * few bytes, one missing chunk is a hole in the world.
   *
   * Not an LRU, and not evictable: forgetting an entry would silently withdraw terrain a player is standing
   * on. It grows with the number of *columns* anyone has ever dug in, holding a two- or three-element set
   * each, and is rebuilt by [restore] from the saved edits it describes.
   */
  private val editedSlabs = HashMap<Pair<Int, Int>, MutableSet<Int>>()

  /**
   * Moves whenever digging grows a column's slabs, which is the only way a view with every column known can still
   * change. Lets `ChunkStreamSystem` skip a manifest nothing can have changed. A column that becomes known does not
   * move it: only a view that is still incomplete waits for one, and that is computed every tick anyway.
   */
  val slabEpoch: Long get() = slabChanges

  private var slabChanges = 0L

  /**
   * True while [editFluid] is inside the store. [onChunkChanged] is the store's callback, so this is how it
   * learns that the change must not track the chunk.
   */
  private var writingFluid = false

  /** Per chunk, voxel index to the [VoxelEdit] it ended this tick in. */
  private val pending = LinkedHashMap<ChunkPos, MutableMap<Int, Long>>()
  private val pendingFrom = HashMap<ChunkPos, Int>()
  private val pendingBaked = HashSet<ChunkPos>()
  private val pendingWhole = HashSet<ChunkPos>()

  val config: WorldConfig get() = loaded.config

  val wrap: WorldWrap get() = loaded.wrap

  private fun build(): Loaded {
    val generated = worldService.generated
    val config = generated.config

    val cache = ChunkCache(
      seed = config.seed,
      pipelineVersion = generated.world.pipelineVersion,
      generate = { loadBase(it, generated.materializer) },
      hotCapacity = settings.hotChunkCapacity
    )

    val store = ChunkStore(config, cache, MemoryBlobStore(), onChanged = ::onChunkChanged)

    // Reads merged voxels, never a base: a walkable span or an opacity cell computed from terrain that
    // ignores what players built would be wrong in exactly the places it matters most.
    val agent = AgentProfile.forMaxSlope(config.voxelSize, settings.maxWalkSlopeDegrees)
    val derived = DerivedStore(voxels = store::merged, agent = agent, structures = ::structureCellsOf)

    LOG.info {
      "Chunk streaming ready: ${config.chunkSize}x${config.chunkSize}x${config.chunkHeight} chunks, " +
          "view radius ${settings.viewRadiusChunks} (${settings.chunksAcrossView}x${settings.chunksAcrossView})"
    }

    return Loaded(config, WorldWrap(config), generated.columns, cache, store, derived)
  }

  /** Where the walk tables read player-built cells from. Null until the structure layer registers. */
  private var structures: StructureCellSource? = null

  fun useStructures(source: StructureCellSource) {
    structures = source
  }

  private fun structureCellsOf(chunk: ChunkPos): StructureCells? {
    return structures?.cellsOf(chunk)
  }

  /**
   * Rebuilds the walk tables of [chunks] after building pieces in them changed. Unlike a carve this changes no
   * voxel, so nothing is journaled and no client is sent a patch: the pieces reach clients as static entities.
   */
  fun structuresChanged(chunks: Collection<ChunkPos>) {
    for (chunk in chunks) {
      loaded.derived.track(chunk)
      loaded.derived.invalidate(chunk)
    }
  }

  /** Normalises a client-supplied or computed address across the world seam. Never wraps z; up is not a loop. */
  fun normalise(chunk: ChunkPos): ChunkPos = loaded.wrap.normalise(chunk)

  /**
   * Which vertical slabs hold a *surface* in this chunk column - somewhere the world stops being one thing and
   * starts being another, and so somewhere there is geometry to draw.
   *
   * Two surfaces qualify: the terrain, from the column's lowest ground to its highest, and the sea, whose slabs
   * [seaSurfaceSlabs] works out. Usually that is one or two slabs and never normally more than four, so this
   * is what lets the subscription be vertically thin without being vertically wrong: it reads the
   * *heightfield* rather than trusting the player's own `z`, so a player standing at sea level under a 300 m
   * mountain is still offered the mountain.
   *
   * ### Not contiguous, which is the whole point
   *
   * An earlier version returned the span from the seabed up to the water surface, which for the 2.5 km ocean
   * margin is a seabed 800 m down and so five slabs - four of them solid water fill that the client meshes to
   * nothing, after the server has generated them. The gap between the two surfaces is exactly what a caller
   * wants skipped, so the return type has to be able to express a hole.
   *
   * ### Sea level stands in for the water surface
   *
   * Real water level varies per column - lakes and rivers sit above it - but sampling that here would add a
   * second field query to a method whose entire justification is being cheap. A mountain lake's surface is
   * within metres of its own terrain, which the terrain term already covers; the ocean is the case where the
   * two diverge by hundreds of metres, and there sea level is exact. Getting *which slab* that is wrong is what
   * made open water render as nothing at all - see [seaSurfaceSlabs].
   *
   * ### Cached, and it must be
   *
   * The uncached call is not cheap: `heights` does a feature-index query and then evaluates multi-octave
   * noise for all 1024 columns of the chunk. A manifest asks about a whole view volume - 121 chunks at the
   * default radius - and a manifest is recomputed every time a player crosses a chunk boundary, which at
   * walking pace is every thirty-two metres. Uncached that is over a hundred thousand height evaluations on
   * the tick thread against a fifty-millisecond budget.
   *
   * Caching the *generated* half is sound rather than a gamble: it is a pure function of the base heightfield
   * and the vector features, both immutable after world creation, so nothing can invalidate it and there is
   * deliberately no invalidation path.
   *
   * ### Player edits are not part of that argument, and used to be assumed into it
   *
   * The old note here reasoned that an edit changes voxels rather than the heightfield and therefore cannot
   * invalidate the cache. True, and it answered the wrong question: this method decides where there is
   * *content worth streaming*, and a carve creates content in a slab the heightfield does not mention.
   * [editedSlabs] holds that half and is unioned in on read - so the expensive computation stays cached and
   * uninvalidated while the answer still moves when somebody digs.
   */
  fun surfaceSlabsOf(column: ChunkPos): IntArray {
    val key = column.x to column.y
    val generated = slabs[key]
      ?: sampleColumn(column, columnHeights[heightKeyOf(column)]).also { takeColumn(column, it) }.slabs

    return withEdits(key, generated)
  }

  /**
   * Starts the generated slabs of [column] computing on a [ChunkWorkers] thread, unless they are cached or
   * already being computed. The answer shows up in [cachedSlabsOf] on a later tick.
   *
   * This is what [surfaceSlabsOf] costs on fresh ground - a feature query and noise for every column of the
   * chunk, 100 ms or more - so a tick that has to wait for it stalls for that long, and so does everything the
   * tick had already computed and not yet sent. [sampleColumn] reads only the immutable world, so any thread may
   * run it; the caches are only ever touched here, on the tick.
   *
   * The heights it samples on the way are kept too, so that [surfaceElevationAt] finds them wherever a player
   * has terrain.
   */
  fun requestSurfaceSlabs(column: ChunkPos) {
    val key = column.x to column.y
    if (key in slabs || key in slabsInFlight) return

    val knownHeights = columnHeights[heightKeyOf(column)]
    slabsInFlight.add(key)
    workers.submit(
      work = { sampleColumn(column, knownHeights) },
      deliver = { result ->
        slabsInFlight.remove(key)
        result.onSuccess { takeColumn(column, it) }
          .onFailure { LOG.warn(it) { "Slabs of column $key failed; the next manifest asks again" } }
      }
    )
  }

  private val slabsInFlight = HashSet<Pair<Int, Int>>()

  /** Whether [requestSurfaceSlabs] has [column] on a worker already. */
  fun slabsInFlight(column: ChunkPos): Boolean = (column.x to column.y) in slabsInFlight

  /** What one pass over a column's heightfield yields. */
  internal class SampledColumn(val heights: ColumnHeights, val slabs: IntArray)

  /** Pure, so it may run on any thread. */
  private fun sampleColumn(column: ChunkPos, knownHeights: ColumnHeights?): SampledColumn {
    val heights = knownHeights ?: sampleHeights(column)

    return SampledColumn(heights, computeSurfaceSlabs(column, heights))
  }

  private fun takeColumn(column: ChunkPos, sampled: SampledColumn) {
    keepHeights(column, sampled.heights)

    // A synchronous [surfaceSlabsOf] may have got there first, and its answer is the same one.
    val key = column.x to column.y
    if (key in slabs) return

    computed++
    metrics.slabComputed()
    slabs[key] = sampled.slabs
  }

  /**
   * The cached slabs, or `null` if the *generated* half has not been computed yet.
   *
   * Lets a caller distinguish "free" from "expensive" and spend a budget accordingly, rather than discovering
   * the cost after paying it. See [ChunkStreamConfig.slabComputationsPerTick].
   *
   * Unions the edits exactly as [surfaceSlabsOf] does. Anything else would have the budgeted path in
   * `ChunkStreamSystem.desiredChunks` offer a narrower set than the unbudgeted one, so terrain would appear
   * and then be withdrawn depending on which branch a tick happened to take.
   */
  fun cachedSlabsOf(column: ChunkPos): IntArray? {
    val key = column.x to column.y
    return slabs[key]?.let { withEdits(key, it) }
  }

  /**
   * The generated slabs plus whatever digging has added to this column, ascending.
   *
   * Returns [generated] itself in the overwhelmingly common case of a column nobody has touched, and in the
   * case where the shaft never left the slabs the heightfield already named - so the hot path stays a bare
   * array return and allocates nothing.
   */
  private fun withEdits(column: Pair<Int, Int>, generated: IntArray): IntArray {
    val edited = editedSlabs[column] ?: return generated
    if (edited.all { it in generated }) return generated

    val merged = sortedSetOf<Int>()
    for (z in generated) merged.add(z)
    merged.addAll(edited)

    return merged.toIntArray()
  }

  private var computed = 0

  /**
   * How many columns' slabs have actually been computed rather than served from cache.
   *
   * Exposed so the cache can be tested for what it is - a performance property - without a timing assertion.
   * A test that recomputes the same manifest and watches this stay still is deterministic; one that watches a
   * stopwatch is not.
   */
  val slabComputations get() = computed

  /**
   * Column heights per horizontal chunk, because one lookup builds all 1 024 of them.
   *
   * `ChunkHeightSampler.heights` evaluates every column in the chunk and every vector feature reaching it, so
   * asking it for one column costs the same as asking for the whole block. That was tolerable while the only
   * callers were manifest building and the occasional teleport; it is not now that [surfaceElevationAt] is on
   * `MoveSystem`'s per-step path, where a party walking together would rebuild the same block once per entity
   * per tile.
   *
   * Synchronized, unlike the other caches here: planners off the tick ask [surfaceElevationAt] too.
   */
  private val columnHeights: MutableMap<Long, ColumnHeights> = Collections.synchronizedMap(Lru(COLUMN_HEIGHT_CAPACITY))

  private fun heightsOf(column: ChunkPos): ColumnHeights {
    return columnHeights.getOrPut(heightKeyOf(column)) { sampleHeights(column) }
  }

  private fun heightKeyOf(column: ChunkPos): Long {
    return (column.x.toLong() shl 32) or (column.y.toLong() and 0xFFFFFFFFL)
  }

  private fun sampleHeights(column: ChunkPos): ColumnHeights {
    return loaded.columns.heights(ChunkPos(column.x, column.y, 0), 0)
  }

  /** A column named from across the world seam is left out: readers ask under its one [normalise]d name. */
  private fun keepHeights(column: ChunkPos, heights: ColumnHeights) {
    if (normalise(column) == column) columnHeights[heightKeyOf(column)] = heights
  }

  private val heightsWithWorkers = HashSet<Long>()

  /**
   * Whether [surfaceElevationAt] would answer from memory. When not, a worker is asked for the column, so a
   * later call finds it: for ground nobody looks at yet, which is not worth sampling on the tick.
   */
  fun isGroundKnownAt(voxelX: Long, voxelY: Long): Boolean {
    // Off the world, which is an answer and costs nothing.
    val localised = ChunkCoords.localise(loaded.config, voxelX, voxelY, 0) ?: return true
    val column = normalise(localised.chunk)
    val key = heightKeyOf(column)

    if (key in columnHeights) return true
    if (key in heightsWithWorkers || slabsInFlight(column)) return false
    // Few at a time: these workers also encode the terrain players wait for.
    if (heightsWithWorkers.size >= HEIGHTS_WITH_WORKERS) return false

    heightsWithWorkers.add(key)
    workers.submit(
      work = { sampleHeights(column) },
      deliver = { result ->
        heightsWithWorkers.remove(key)
        result.onSuccess { keepHeights(column, it) }
          .onFailure { LOG.warn(it) { "Heights of $column failed; the next ask tries again" } }
      }
    )

    // Without workers the answer is there already.
    return key in columnHeights
  }

  /**
   * What the tick reads at once when a player comes to stand somewhere: the column's heights and slabs, and the
   * chunk with the ground in it. Made off the tick, where nobody has terrain yet and all of it is cold.
   */
  class ArrivalGround internal constructor(
    internal val column: ChunkPos,
    internal val sampled: SampledColumn,
    internal val ground: EncodedBase,
  )

  /** Pure, so it may run on any thread. */
  fun makeArrivalGround(at: Vec3L): ArrivalGround {
    val localised = localisedArrival(at)
    val column = localised.chunk
    val sampled = sampleColumn(column, knownHeights = null)
    val ground = groundChunkOf(localised, sampled.heights)

    return ArrivalGround(column, sampled, encodeBase(ground, worldService.generated.materializer.materialize(ground)))
  }

  fun takeArrivalGround(arrival: ArrivalGround) {
    takeColumn(arrival.column, arrival.sampled)
    takeBase(arrival.ground)
  }

  /** Whether a player can be put down at [at] without the tick having to generate the ground there. */
  fun isArrivalReady(at: Vec3L): Boolean {
    val localised = localisedArrival(at)
    val column = localised.chunk
    val heights = columnHeights[heightKeyOf(column)] ?: return false

    return (column.x to column.y) in slabs && hasBase(groundChunkOf(localised, heights))
  }

  /** [isArrivalReady], and when not, a worker is asked for the ground, so that a later call finds it ready. */
  fun prepareArrival(at: Vec3L): Boolean {
    if (!isReady || isArrivalReady(at)) return true

    val column = localisedArrival(at).chunk
    if (!arrivalsWithWorkers.add(column)) return false
    workers.submit(
      work = { makeArrivalGround(at) },
      deliver = { result ->
        arrivalsWithWorkers.remove(column)
        result.onSuccess { takeArrivalGround(it) }
          .onFailure { LOG.warn(it) { "The ground at $at could not be made ready; the next ask tries again" } }
      }
    )

    // Without workers it is there already.
    return isArrivalReady(at)
  }

  private val arrivalsWithWorkers = HashSet<ChunkPos>()

  private fun localisedArrival(at: Vec3L): ChunkCoords.Localised {
    val inside = ChunkCoords.insideWorld(loaded.config, at)

    // The slab is not known before the heights are, so the column is named by slab zero.
    return ChunkCoords.localise(loaded.config, inside.x, inside.y, 0)!!
  }

  private fun groundChunkOf(at: ChunkCoords.Localised, heights: ColumnHeights): ChunkPos {
    val standingZ = ChunkCoords.standingZ(loaded.config, heights[at.localX, at.localY])

    return at.chunk.copy(z = ChunkCoords.chunkOf(loaded.config, Vec3L(0, 0, standingZ)).z)
  }

  /** Whether [chunk] as generated is in memory, so that reading it does not generate it. */
  private fun hasBase(chunk: ChunkPos): Boolean {
    return loaded.cache.peek(chunk) != null || encoded[chunk, 0] != null
  }

  private fun takeBase(base: EncodedBase) {
    metrics.baseLookups(BaseSource.GENERATED)
    loaded.cache.adopt(base.encoded.chunk, base.voxels)
    encoded.put(base.encoded)
  }

  private fun computeSurfaceSlabs(column: ChunkPos, heights: ColumnHeights): IntArray {
    val seaSlabs = ChunkCoords.seaSurfaceSlabs(loaded.config)

    var lowest = Double.POSITIVE_INFINITY
    var highest = Double.NEGATIVE_INFINITY

    for (localY in 0 until loaded.config.chunkSize) {
      for (localX in 0 until loaded.config.chunkSize) {
        val height = heights[localX, localY]
        if (height < lowest) lowest = height
        if (height > highest) highest = height
      }
    }

    // A column source that produced nothing finite is a bug rather than a flat world, but refusing to guess
    // is better than subscribing to a slab chosen by an infinity.
    if (!lowest.isFinite() || !highest.isFinite()) {
      LOG.warn { "Column heights for $column are not finite; falling back to the sea-surface slabs" }
      return seaSlabs.sorted().toIntArray()
    }

    // A sorted set rather than arithmetic on the ranges, because the water slabs and cave passages may fall
    // inside the terrain span, immediately above or below it, or hundreds of metres away, and the fast path is
    // the one where everything coincides and collapses to a single entry.
    val found = sortedSetOf<Int>().apply { addAll(seaSlabs) }
    for (z in loaded.config.chunkZOf(lowest)..loaded.config.chunkZOf(highest)) {
      found.add(z)
    }

    // GeneratedWorld.contentSlabsOf also unions in intersecting cave passages, which the terrain heightfield
    // span above cannot see at all - without this, a cave below the surface slab is generated, cached, and
    // never subscribed to, so a player walking into a passage finds the ground in front of them does not exist.
    for (z in worldService.generated.contentSlabsOf(column.x, column.y)) {
      found.add(z)
    }

    return found.toIntArray()
  }

  /** The authoritative merged chunk: base with every edit applied, or the baked blob. */
  /**
   * Ground elevation in metres at a world voxel column, straight from the heightfield.
   *
   * Read from the *heightfield* rather than by scanning voxels, which is what makes it affordable: it is a
   * raster sample plus a feature query, not a chunk generation. It therefore reports the top of the **base
   * terrain** and knows nothing about player edits - fine for putting somebody on the ground, wrong for
   * anything that has to agree with what the player can walk on. Use [derived] for that.
   *
   * Sea level is not applied here. A submarine column reports its seabed, and it is the caller's business to
   * decide whether standing there makes sense.
   *
   * From any thread: it reads only the immutable world and the synchronized [columnHeights].
   */
  fun surfaceElevationAt(voxelX: Long, voxelY: Long): Double? {
    val localised = ChunkCoords.localise(loaded.config, voxelX, voxelY, 0) ?: return null
    val column = normalise(localised.chunk)

    return heightsOf(column)[localised.localX, localised.localY]
  }

  fun merged(chunk: ChunkPos): VoxelChunk = loaded.store.merged(chunk)

  private val baseSummaries = Lru<ChunkPos, ColumnSummary>(BASE_SUMMARY_CAPACITY)
  private val summariesWithWorkers = HashSet<ChunkPos>()

  /**
   * The column summary of [chunk] when it is known, else null - and then a worker is asked for it, so a later
   * ask finds it.
   *
   * Never built on the tick, unlike `derived().summaryOf`: a weather check runs for every creature in the world,
   * most of them on ground no player has near, and building there means generating the chunk first. Only a chunk
   * somebody dug in is answered at once, from the derived store, because its edits belong to the tick.
   */
  fun summaryIfKnown(chunk: ChunkPos): ColumnSummary? {
    if (isEdited(chunk)) return loaded.derived.summaryOf(chunk)

    baseSummaries[chunk]?.let { return it }
    askWorkerForSummary(chunk)

    // Without workers the answer is there already.
    return baseSummaries[chunk]
  }

  private fun askWorkerForSummary(chunk: ChunkPos) {
    // Few at a time: these workers also encode the terrain players wait for.
    if (chunk in summariesWithWorkers || summariesWithWorkers.size >= SUMMARIES_WITH_WORKERS) return

    val base = workerBaseOf(chunk)
    summariesWithWorkers.add(chunk)

    workers.submit(
      work = { ColumnSummary.of(base.voxels) },
      deliver = { result ->
        summariesWithWorkers.remove(chunk)
        result.onSuccess { if (!isEdited(chunk)) baseSummaries[chunk] = it }
          .onFailure { LOG.warn(it) { "Column summary of $chunk failed to build; the next ask tries again" } }
      }
    )
  }

  /** The chunk as generated, with no edits: what tells generated water from water placed since. */
  fun base(chunk: ChunkPos): VoxelChunk {
    return loaded.store.base(chunk)
  }

  /**
   * The generated macro navigation graph, straight from the world tier.
   *
   * Exposed here rather than reached through `WorldService` by the navigation package for the same reason
   * `derived()` and [surfaceElevationAt] are: this class is the one place that knows the world is loaded and
   * owns everything derived from it, so a second door onto the same data is a second thing to get the boot
   * ordering wrong with.
   */
  fun navGraphSource(): NavGraph = worldService.generated.world.navGraph

  fun revisionOf(chunk: ChunkPos): Int = revisions[chunk] ?: 0

  /** Every chunk edited since the last call, as it is now. Tick thread, like every edit. */
  fun drainUnsaved(): List<SavedEdit> {
    if (unsaved.isEmpty()) return emptyList()

    val saved = unsaved.mapNotNull { chunk ->
      loaded.store.editOf(chunk)?.let { SavedEdit(chunk, revisionOf(chunk), it) }
    }
    unsaved.clear()
    metrics.journal(0, 0L)

    return saved
  }

  /** Puts [chunks] back into the next [drainUnsaved], because their write failed. */
  fun markUnsaved(chunks: Collection<ChunkPos>) {
    chunks.forEach(::noteUnsaved)
  }

  private fun noteUnsaved(chunk: ChunkPos) {
    if (unsaved.isEmpty()) firstUnsavedNanos = System.nanoTime()
    unsaved.add(chunk)
    metrics.journal(unsaved.size, firstUnsavedNanos)
  }

  /** When the oldest edit now in [unsaved] was made; meaningful only while it is not empty. */
  private var firstUnsavedNanos = 0L

  /**
   * Puts back the edits an earlier run saved, before anything has read or edited those chunks. The revision
   * comes back too: a client that cached a chunk at that revision must not be told it is current under a
   * different one, and revision 0 would send the bare base.
   */
  fun restore(saved: SavedEdit) {
    require(saved.revision > 0) { "${saved.chunk} was saved at revision ${saved.revision}; an edit is above 0" }

    loaded.store.restore(saved.chunk, saved.edit)
    takeRestored(saved)
  }

  private fun takeRestored(saved: SavedEdit) {
    revisions[saved.chunk] = saved.revision
    recordEdited(saved.chunk, track = false)
    restoredGround.add(saved.chunk)
  }

  /**
   * Takes in a saved edit while the world runs: the chunk may have been read, streamed and walked on already.
   * Whoever holds it holds an older state, so they are sent the chunk whole.
   *
   * It replaces edits made here only once they are saved: the node that owned the chunk since then built on them.
   *
   * @return false when the chunk is already at that revision or beyond
   */
  fun adopt(saved: SavedEdit): Boolean {
    val held = revisionOf(saved.chunk)
    if (saved.revision <= held) return false
    check(saved.chunk !in unsaved) {
      "${saved.chunk} has unsaved edits at revision $held, the saved edit at revision ${saved.revision} cannot replace it"
    }

    loaded.store.replace(saved.chunk, saved.edit)
    takeRestored(saved)
    resendWhole(saved.chunk)

    return true
  }

  private fun resendWhole(chunk: ChunkPos) {
    pending.getOrPut(chunk) { LinkedHashMap() }
    pendingFrom.putIfAbsent(chunk, 0)
    pendingWhole.add(chunk)

    // Which voxels changed is not known here, so every chunk whose mesh may read into this one draws again.
    for (dz in -1..1) {
      for (dy in -1..1) {
        for (dx in -1..1) {
          if (dx == 0 && dy == 0 && dz == 0) continue
          touchApronNeighbour(normalise(ChunkPos(chunk.x + dx, chunk.y + dy, chunk.z + dz)))
        }
      }
    }
  }

  fun derived(): DerivedStore = loaded.derived

  /**
   * The payload for a chunk at its current revision, encoding and compressing only on a miss.
   *
   * Compression is chosen per payload rather than applied unconditionally, mirroring `DeflatedBlobStore`:
   * a chunk that is entirely air or entirely bedrock encodes to thirteen bytes and *grows* to nineteen if
   * deflated, and most of a world is one of those two.
   */
  fun encodedOf(chunk: ChunkPos): Encoded {
    val revision = revisionOf(chunk)
    encoded[chunk, revision]?.let {
      metrics.encodedCache(hit = true)
      return it
    }
    metrics.encodedCache(hit = false)

    if (revision == 0) return storeBase(chunk, loaded.store.base(chunk))

    val result = encode(chunk, revision, loaded.store.merged(chunk), baseHashOf(chunk))
    encoded.put(result)
    return result
  }

  /**
   * What the hot tier calls on a miss: the stored revision-0 payload, decoded, or else a freshly generated
   * base, stored so that the next miss is cheap. Gives the same chunk either way, as `ChunkCache` requires.
   */
  private fun loadBase(chunk: ChunkPos, materializer: ChunkMaterializer): VoxelChunk {
    encoded[chunk, 0]?.let {
      metrics.baseLookups(BaseSource.STORED)
      return it.voxels()
    }

    metrics.baseLookups(BaseSource.GENERATED)
    val voxels = materializer.materialize(chunk)
    // Encoding costs about a millisecond here, on top of the twenty the generation took.
    storeBase(chunk, voxels)
    return voxels
  }

  /** The stored revision-0 payload of [chunk], encoded from [voxels], its base, only if there is none yet. */
  private fun storeBase(chunk: ChunkPos, voxels: VoxelChunk): Encoded {
    encoded[chunk, 0]?.let { return it }

    return encodeBase(chunk, voxels).encoded.also { encoded.put(it) }
  }

  private fun encode(chunk: ChunkPos, revision: Int, voxels: VoxelChunk, baseHash: Long): Encoded {
    val raw = RleCodec.encode(voxels)

    val deflated = if (raw.size >= settings.deflateMinimumBytes) deflate(raw) else null
    val useDeflate = deflated != null && deflated.size < raw.size

    return Encoded(
      chunk = chunk,
      revision = revision,
      compression = if (useDeflate) ChunkDataSMSG.Compression.DEFLATE else ChunkDataSMSG.Compression.NONE,
      payload = if (useDeflate) deflated else raw,
      baseHash = baseHash,
      encodedBytes = raw.size
    )
  }

  /**
   * The payload for [chunk] if it can go out now, or null while it is still being made.
   *
   * An unedited chunk is generated, encoded and compressed on a [ChunkWorkers] thread, at most
   * [ChunkStreamConfig.encodesPerTick] of them per tick and each only once however many players want it. An
   * edited chunk is encoded here, because one that is dug every tick must not wait. A worker only makes its base
   * first where that is not in memory, as after a restart.
   */
  fun readyDataMessage(chunk: ChunkPos): ChunkDataSMSG? {
    val revision = revisionOf(chunk)
    encoded[chunk, revision]?.let {
      metrics.encodedCache(hit = true)
      return messageOf(it)
    }
    metrics.encodedCache(hit = false)

    if (chunk in inFlight) return null
    if (encodesLeft <= 0) {
      metrics.exhausted(ChunkStreamMetrics.Allowance.ENCODE)
      return null
    }
    encodesLeft--
    metrics.spent(ChunkStreamMetrics.Allowance.ENCODE, 1)

    if (revision > 0 && hasBase(chunk)) return dataMessageFor(chunk)

    inFlight.add(chunk)
    // Nothing is stored for revision 0 - that was the miss above - so the worker has the hot chunk or generates.
    val base = workerBaseOf(chunk)
    workers.submit(
      work = { metrics.worked(generated = base.generates) { encodeBase(chunk, base.voxels) } },
      deliver = { result -> takeEncoded(chunk, generated = base.generates, result) }
    )

    return readyCached(chunk)
  }

  /** Resets the per-tick budget of [readyDataMessage]. Called once at the start of every tick. */
  fun beginTick() {
    encodesLeft = settings.encodesPerTick
    publishCacheStatistics()
  }

  /** Hands the tick-owned cache counts to the meters, which the scrape reads on its own thread. */
  private fun publishCacheStatistics() {
    if (!loading.isInitialized()) return

    // Only the hot hits: a miss there is [loadBase], which counts what it did itself.
    val cache = loaded.cache
    metrics.baseLookups(BaseSource.HOT, cache.hits)
    cache.resetStatistics()

    metrics.cached(
      hotChunks = cache.hotSize,
      encodedPayloads = encoded.size,
      encodedBytes = encoded.bytes,
      encodedEvictions = encoded.evictions
    )
  }

  /** The size of [chunk]'s payload at [revision], if one is cached; for choosing between a patch and a snapshot. */
  fun cachedPayloadSize(chunk: ChunkPos, revision: Int): Int? {
    return encoded[chunk, revision]?.payload?.size
  }

  private fun readyCached(chunk: ChunkPos): ChunkDataSMSG? {
    val revision = revisionOf(chunk)
    if (revision > 0 && hasBase(chunk)) return dataMessageFor(chunk)

    return encoded[chunk, revision]?.let { messageOf(it) }
  }

  /**
   * Where a worker gets [chunk]'s base from: the hot chunk, the stored payload, or else by generating it. Taken
   * on the tick, because neither cache is safe to read from another thread.
   */
  private class WorkerBase(
    val chunk: ChunkPos,
    private val hot: VoxelChunk?,
    private val stored: Encoded?,
    private val materializer: ChunkMaterializer
  ) {
    val generates get() = hot == null && stored == null

    /** Read on the worker. */
    val voxels by lazy { hot ?: stored?.voxels() ?: materializer.materialize(chunk) }
  }

  private fun workerBaseOf(chunk: ChunkPos): WorkerBase {
    val hot = loaded.cache.peek(chunk)
    val stored = if (hot == null) encoded[chunk, 0] else null

    metrics.baseLookups(
      when {
        hot != null -> BaseSource.HOT
        stored != null -> BaseSource.STORED
        else -> BaseSource.GENERATED
      }
    )
    return WorkerBase(chunk, hot, stored, worldService.generated.materializer)
  }

  internal class EncodedBase(val encoded: Encoded, val voxels: VoxelChunk)

  /** Pure, so it may run on any thread. */
  private fun encodeBase(chunk: ChunkPos, voxels: VoxelChunk): EncodedBase {
    return EncodedBase(encode(chunk, revision = 0, voxels, BaseHash.of(voxels)), voxels)
  }

  private fun takeEncoded(chunk: ChunkPos, generated: Boolean, result: Result<EncodedBase>) {
    inFlight.remove(chunk)

    val base = result.getOrElse {
      LOG.warn(it) { "Encoding $chunk failed; the next request tries again" }
      return
    }

    if (generated) loaded.cache.adopt(chunk, base.voxels)

    // Kept even if a carve landed meanwhile: it is still the base, and the wire asks for the new revision.
    encoded.put(base.encoded)
  }

  private val inFlight = HashSet<ChunkPos>()
  private var encodesLeft = settings.encodesPerTick

  fun dataMessageFor(chunk: ChunkPos): ChunkDataSMSG {
    return messageOf(encodedOf(chunk))
  }

  private fun messageOf(payload: Encoded): ChunkDataSMSG {
    return ChunkDataSMSG(
      chunk = payload.chunk,
      revision = payload.revision,
      encoding = ChunkDataSMSG.Encoding.RLE_V2,
      compression = payload.compression,
      payload = payload.payload,
      baseHash = payload.baseHash,
      biome = biomeOf(payload.chunk)
    )
  }

  /** The biome at the centre of [chunk]'s column: one answer per column, so the frayed edges stay on the server. */
  private fun biomeOf(chunk: ChunkPos): Biome {
    val config = worldService.config
    val centre = config.chunkSize / 2.0

    return worldService.generated.materializer.surface.biomeAt(
      (chunk.x * config.chunkSize + centre) * config.voxelSize,
      (chunk.y * config.chunkSize + centre) * config.voxelSize
    )
  }

  /** Read off the stored base payload, so an edited chunk does not hash its base again at every revision. */
  private fun baseHashOf(chunk: ChunkPos): Long {
    encoded[chunk, 0]?.let { return it.baseHash }

    return storeBase(chunk, loaded.store.base(chunk)).baseHash
  }

  /**
   * Removes rock in the shape of [brush], bumping each affected chunk's revision and queueing the change.
   *
   * The single entry point for terrain mutation, and deliberately the only place that touches
   * `ChunkStore.carve` - so no caller can change the world without the revision moving and the subscribers
   * being told, which are the two things that would otherwise silently desynchronise every client holding the
   * chunk.
   *
   * ### One brush, one pass, however many chunks it reaches
   *
   * A brush is a shape in *world* space, so unlike the per-voxel entry point this replaces it can straddle
   * chunk borders and the world seam. Each voxel is localised and its chunk normalised - a coordinate east of
   * the eastern edge is a real place, the same place as one in the west, and the generator has to be asked
   * about it under the name it knows. Two different addresses can therefore normalise to the same chunk, which
   * is why removals are accumulated into a map per normalised chunk before anything is applied.
   *
   * Each chunk is then carved **once**, with its whole batch. Carving per voxel would bump the revision
   * seventy times for one swing, queue seventy patches, and invalidate the derived structures seventy times.
   *
   * ### What the brush offers is a ceiling, not a subtraction
   *
   * A voxel the brush half covers is offered `Occupancy.of(1 - removed)`: *at most this much may remain*. It
   * is not "take this fraction of what is left", and the difference matters twice over. Applying the same
   * brush twice is then a no-op rather than eroding the voxel a second time, and two overlapping brushes
   * compose by taking the lower ceiling regardless of the order they arrive in. It is also the rule
   * `ChunkMaterializer.carve` already uses for generated voids - `if (reduced < current)` - so a shaft the
   * generator cut and a shaft a player dug are computed the same way.
   *
   * @return every voxel that actually changed, with what was there before, for whatever turns rock into items
   */
  fun carve(brush: CarveBrush): CarveResult {
    val config = loaded.config

    /** One voxel the brush wants, before the store has been asked whether there is anything there to take. */
    class Offer(
      val index: Int,
      val voxelX: Long,
      val voxelY: Long,
      val voxelZ: Int,
      val ceiling: Int
    )

    // Grouped by *normalised* chunk, because two brush voxels either side of the world seam are two addresses
    // for one chunk and must not become two batches that overwrite each other's revision. Within a chunk,
    // keyed by voxel index so that pair collapses to one offer at the lower ceiling.
    val batches = LinkedHashMap<ChunkPos, LinkedHashMap<Int, Offer>>()

    brush.forEachVoxel { voxelX, voxelY, voxelZ, removed ->
      val localised = ChunkCoords.localise(config, voxelX, voxelY, voxelZ.toLong())
      if (localised != null) {
        val chunk = normalise(localised.chunk)
        val index = ChunkCoords.voxelIndex(config, localised.localX, localised.localY, localised.localZ)
        val offer = Offer(index, voxelX, voxelY, voxelZ, Occupancy.of(1.0 - removed))

        batches.getOrPut(chunk) { LinkedHashMap() }
          .merge(index, offer) { held, incoming -> if (incoming.ceiling < held.ceiling) incoming else held }
      }
    }

    if (batches.isEmpty()) return CarveResult.NOTHING

    val carved = ArrayList<CarvedVoxel>()
    val touched = LinkedHashSet<ChunkPos>()

    for ((chunk, offers) in batches) {
      // Read before carving: a removal records how much is left, never what it was, so this is the only
      // moment the prior material is still knowable without regenerating the base.
      val before = loaded.store.merged(chunk)

      val effective = ArrayList<Int>(offers.size)
      val prior = ArrayList<CarvedVoxel>(offers.size)

      for (offer in offers.values) {
        val held = before.occupancy[offer.index].toInt() and 0xFF
        if (offer.ceiling >= held) continue

        // Bedrock-like materials and the wall beside a fluid that would not run into the hole. See CarveRules.
        if (!CarveRules.mayCarve(before, offer.index, waterFlows = settings.allowWaterBreach)) continue

        effective.add(ChunkDelta.pack(offer.index, offer.ceiling))
        prior.add(
          CarvedVoxel(
            chunk = chunk,
            voxelX = offer.voxelX,
            voxelY = offer.voxelY,
            voxelZ = offer.voxelZ,
            priorBlock = BlockType.of(before.blocks[offer.index].toInt() and 0xFF),
            priorOccupancy = held,
            remainingOccupancy = offer.ceiling
          )
        )
      }

      if (effective.isEmpty()) continue

      val from = revisionOf(chunk)
      val removals = effective.sorted().toIntArray()
      val outcome = loaded.store.carve(chunk, removals)
      if (outcome.changed == 0) continue

      val edits = editsOf(removals, before)
      announce(chunk, from, edits, outcome.baked)
      reportOpened(chunk, edits)

      carved.addAll(prior)
      touched.add(chunk)

      LOG.debug {
        "Carved ${outcome.changed} voxels from $chunk, revision $from -> ${revisionOf(chunk)}" +
            if (outcome.baked) " (baked)" else ""
      }
    }

    return if (carved.isEmpty()) CarveResult.NOTHING else CarveResult(carved, touched)
  }

  /**
   * Writes fluid into [chunk] or takes it out again. Each edit may only turn air or water into air or water.
   *
   * That rule lets a simulation write from a stale copy of the chunk: an edit aimed at a voxel that has since
   * become rock, or one that would put water into rock, is dropped instead of applied.
   *
   * Unlike a carve, this does not make the chunk one whose walkability is kept. A flood far from any player must
   * not grow the derived store or queue rebuilds nobody reads; a chunk somebody holds is tracked already, and is
   * invalidated as usual.
   *
   * @param edits [VoxelEdit]s sorted ascending
   * @return how many voxels changed
   */
  fun editFluid(chunk: ChunkPos, edits: LongArray): Int {
    val target = normalise(chunk)
    val before = loaded.store.merged(target)
    val allowed = edits.filter { isFluidSwap(before, it) }.toLongArray()
    if (allowed.isEmpty()) return 0

    val from = revisionOf(target)
    writingFluid = true
    val outcome = try {
      loaded.store.edit(target, allowed)
    } finally {
      writingFluid = false
    }
    if (outcome.changed == 0) return 0

    announce(target, from, allowed, outcome.baked)
    return outcome.changed
  }

  private fun isFluidSwap(before: VoxelChunk, edit: Long): Boolean {
    val current = VoxelEdit.of(before, VoxelEdit.indexOf(edit))

    return current != edit && isAirOrWater(VoxelEdit.blockOf(current)) && isAirOrWater(VoxelEdit.blockOf(edit))
  }

  private fun isAirOrWater(block: BlockType): Boolean {
    return block == BlockType.AIR || block == BlockType.WATER
  }

  /**
   * Called by [ChunkStore] whenever a chunk's contents change.
   *
   * Bumps the revision, records the slab as one this column now has to be offered, and marks the derived
   * structures stale. The rebuild itself is *not* done here - it is queued and paid for out of a per-tick
   * budget, so one swing of a pick cannot cost the zone thread a walkability rebuild in the middle of a tick.
   *
   * The right place for the [editedSlabs] bookkeeping precisely because it is the single funnel every content
   * change already goes through, whatever route the edit arrived by. An apron-only touch deliberately does
   * *not* reach here: nothing about that chunk changed, so nothing about which slabs hold content did either.
   *
   * ### Tracked as well as invalidated, because `invalidate` alone drops the interesting case
   *
   * `DerivedStore.invalidate` returns early for a chunk that has no entry yet, which is correct on its own
   * terms - there is nothing to keep current. But a shaft dug through the floor of a column reaches a slab
   * nobody had subscribed, so nobody had tracked, and that is exactly where walkability then answered
   * "unknown" for good: `ChunkGroundHeight` fell through to the heightfield, which is not edit-aware, and
   * reported the ground as though the shaft had never been dug.
   *
   * A chunk somebody dug in is a chunk something may walk in, which is the residency argument `track`'s own
   * KDoc makes. It is idempotent, and it costs one entry in the same rebuild queue the invalidation uses.
   * Fluid is the exception; see [editFluid].
   */
  private fun onChunkChanged(chunk: ChunkPos) {
    revisions[chunk] = revisionOf(chunk) + 1
    noteUnsaved(chunk)
    recordEdited(chunk, track = !writingFluid)
  }

  /** What each removal leaves behind, as the voxel's whole state: the same block with less of it, or air. */
  private fun editsOf(removals: IntArray, before: VoxelChunk): LongArray {
    return LongArray(removals.size) { at ->
      val index = ChunkDelta.indexOf(removals[at])
      val remaining = ChunkDelta.remainingOf(removals[at])
      val block = if (remaining == Occupancy.EMPTY) BlockType.AIR else VoxelEdit.blockOf(VoxelEdit.of(before, index))
      VoxelEdit.pack(index, block, remaining)
    }
  }

  /**
   * Queues [edits], already written to [chunk], for the clients that hold it and for the neighbours whose mesh
   * reads into it.
   */
  private fun announce(chunk: ChunkPos, from: Int, edits: LongArray, baked: Boolean) {
    val queued = pending.getOrPut(chunk) { LinkedHashMap() }
    for (edit in edits) {
      queued[VoxelEdit.indexOf(edit)] = edit
    }
    pendingFrom.putIfAbsent(chunk, from)
    if (baked) pendingBaked.add(chunk)

    for (neighbour in apronNeighboursOf(chunk, edits)) {
      touchApronNeighbour(normalise(neighbour))
    }
  }

  /** What every edited chunk needs, whether it was edited this run or restored from an earlier one. */
  private fun recordEdited(chunk: ChunkPos, track: Boolean = true) {
    val edited = editedSlabs.getOrPut(chunk.x to chunk.y) { HashSet(2) }
    val grew = edited.add(chunk.z) or edited.add(chunk.z - 1)
    if (grew) slabChanges++

    if (track) loaded.derived.track(chunk)
    loaded.derived.invalidate(chunk)
    for (listener in changeListeners) listener(chunk)
  }

  /**
   * Which of [chunk]'s neighbours have this chunk in their mesher's apron, given the voxels that actually
   * changed.
   *
   * A neighbour on the low side of an axis reads this chunk's high edge (its [MESH_APRON_HIGH]-cell apron),
   * and a neighbour on the high side reads this chunk's low edge (its [MESH_APRON_LOW]-cell apron) - see
   * `TerrainPatch.Gather` on the client for the geometry this mirrors. A diagonal neighbour only cares when
   * one carved voxel is in *both* aprons at once; a brush that runs along a whole edge without reaching the
   * corner must not spuriously touch it.
   *
   * ### All three axes, because the client's apron has always had three
   *
   * This walked `x` and `y` and left `chunk.z` alone, which read as symmetry not being worth the trouble. It
   * is not symmetry: a chunk draws the surface at its own *floor*, and `TerrainPatch.GatherStrip` crosses
   * into `chunkZ ± 1` to do it, so a carve within [MESH_APRON_LOW] voxels of a slab ceiling changes how the
   * slab above draws its floor. The holder was never told, and `TerrainRenderer.Invalidate` only revisits
   * chunks that recorded this one as *missing* - a slab that is held is not in that list - so the seam stayed
   * stale for the rest of the session. That is the scar a shaft leaves exactly where it crosses a slab
   * boundary.
   *
   * The offsets are a cross product over per-axis reach rather than eight hand-written cases, because in
   * three dimensions there are twenty-six of them and the vertical diagonals are real: a voxel in this
   * chunk's high-x *and* high-z aprons is read by `(x + 1, y, z + 1)`.
   */
  private fun apronNeighboursOf(chunk: ChunkPos, edits: LongArray): Set<ChunkPos> {
    val neighbours = LinkedHashSet<ChunkPos>()
    val size = loaded.config.chunkSize
    val height = loaded.config.chunkHeight

    for (edit in edits) {
      val index = VoxelEdit.indexOf(edit)
      val column = index / height
      val xs = apronOffsetsOf(column % size, size)
      val ys = apronOffsetsOf(column / size, size)
      val zs = apronOffsetsOf(index % height, height)

      for (dz in zs) {
        for (dy in ys) {
          for (dx in xs) {
            if (dx == 0 && dy == 0 && dz == 0) continue
            neighbours.add(ChunkPos(chunk.x + dx, chunk.y + dy, chunk.z + dz))
          }
        }
      }
    }

    return neighbours
  }

  /**
   * Which neighbour offsets along one axis read a voxel at [local] into their mesh apron.
   *
   * Always `0` - this chunk itself, so the cross product above covers the case where only one axis reaches -
   * plus `-1` when the voxel is inside the low neighbour's [MESH_APRON_HIGH] reach, and `+1` when it is
   * inside the high neighbour's [MESH_APRON_LOW] reach. Both can hold at once only for an [extent] smaller
   * than the two aprons together, which no real chunk dimension is; the code allows it rather than asserting
   * against it because the honest answer there is "both".
   */
  private fun apronOffsetsOf(local: Int, extent: Int): List<Int> = buildList(3) {
    if (local < MESH_APRON_HIGH) add(-1)
    add(0)
    if (local >= extent - MESH_APRON_LOW) add(1)
  }

  /**
   * Marks [chunk] as needing to be re-sent, without touching its content or bumping its revision.
   *
   * For a neighbour whose mesh reads into a chunk that was actually carved - see [apronNeighboursOf]. Safe to
   * call for a chunk that already has a real change pending this tick: [pending]'s entry is reused rather than
   * replaced, and [pendingFrom] keeps whichever revision was recorded first, which is always the one from
   * before either change.
   */
  private fun touchApronNeighbour(chunk: ChunkPos) {
    pending.getOrPut(chunk) { LinkedHashMap() }
    pendingFrom.putIfAbsent(chunk, revisionOf(chunk))
  }

  /** Callbacks for voxels a carve emptied, with the chunk and the voxel indices. */
  private val openedListeners = ArrayList<(ChunkPos, IntArray) -> Unit>()

  /**
   * Registers a callback fired with the voxels each carve emptied completely. Like [onChunkChanged] it runs inside
   * the carve, so it must mark and return.
   */
  fun onVoxelsOpened(handler: (ChunkPos, IntArray) -> Unit) {
    openedListeners.add(handler)
  }

  private fun reportOpened(chunk: ChunkPos, edits: LongArray) {
    if (openedListeners.isEmpty()) return

    val opened = edits.filter { VoxelEdit.blockOf(it) == BlockType.AIR }.map(VoxelEdit::indexOf).toIntArray()
    if (opened.isEmpty()) return

    for (listener in openedListeners) listener(chunk, opened)
  }

  /**
   * Registered callbacks for "this chunk's contents changed".
   *
   * A list rather than a single slot because the two existing reactions are already unrelated - the derived
   * structures rebuild, and the subscribers get told - and the navigation graph's is a third: a bridge somebody
   * mined out from under is a chunk change, and the macro edges over it have to be re-tested. Kept as a plain
   * list, called synchronously, because everything here is on the tick thread by construction.
   */
  private val changeListeners = ArrayList<(ChunkPos) -> Unit>()

  /**
   * Registers a callback fired whenever a chunk's contents change, and calls it at once for every chunk
   * already edited: a listener that registers on first use would otherwise never hear of them.
   *
   * The listener runs on the tick thread inside the carve, so it must be cheap and must not itself carve: mark
   * something stale and return. `MacroGraphService` queues an edge index; it does not re-test the edge there.
   */
  fun onChunkChanged(handler: (ChunkPos) -> Unit) {
    changeListeners.add(handler)
    for (chunk in revisions.keys) handler(chunk)
  }

  /**
   * Hands over every change since the last call and forgets them.
   *
   * Drained once per tick by [ChunkStreamSystem]. Coalescing happens on the way in - the pending map is keyed
   * by voxel index and the last write wins - so a player holding a dig key down produces one edit per voxel
   * per tick rather than one message per swing, and a voxel worked twice in a tick is described by where it
   * ended up.
   */
  fun drainChanges(): List<ChunkChange> {
    if (pending.isEmpty()) return emptyList()

    val changes = pending.map { (chunk, edits) ->
      ChunkChange(
        chunk = chunk,
        edits = edits.values.sorted().toLongArray(),
        fromRevision = pendingFrom[chunk] ?: 0,
        toRevision = revisionOf(chunk),
        baked = chunk in pendingBaked,
        whole = chunk in pendingWhole,
      )
    }

    pending.clear()
    pendingFrom.clear()
    pendingBaked.clear()
    pendingWhole.clear()

    return changes
  }

  /** Spends the per-tick derived-structure rebuild budget. Returns how many were rebuilt. */
  fun rebuildDerived(): Int {
    if (settings.derivedRebuildsPerTick == 0) return 0

    val derived = loaded.derived
    val started = System.nanoTime()
    val maxNanos = settings.derivedRebuildMillisPerTick * 1_000_000L
    var begun = 0

    while (begun < settings.derivedRebuildsPerTick) {
      val chunk = beginNextBuild(derived) ?: break
      begun++

      if (!buildDerivedOnWorker(chunk) && !fetchBasesOnWorker(chunk)) {
        // One merge for both: it is the expensive half of either build.
        val merged = loaded.store.merged(chunk)
        val voxelsOf = { wanted: ChunkPos -> if (wanted == chunk) merged else loaded.store.merged(wanted) }
        derived.finishBuild(
          chunk,
          derived.buildTile(chunk, ::structureCellsOf, voxelsOf),
          derived.buildSight(chunk, ::structureCellsOf, voxelsOf)
        )
      }

      // Checked after a handoff too: without workers (tests) the "worker" build ran right here on the tick.
      // With them a handoff costs next to nothing, so only the builds done here move the clock.
      if (System.nanoTime() - started >= maxNanos) break
    }

    return begun
  }

  private fun beginNextBuild(derived: DerivedStore): ChunkPos? {
    while (true) {
      derived.beginBuild()?.let { return it }

      val restored = restoredGround.removeFirstOrNull() ?: return null
      derived.track(restored)
    }
  }

  /**
   * Starts building [chunk]'s walkable tile on a [ChunkWorkers] thread, and says whether it did.
   *
   * A tile takes a pass over 262 144 voxels, and the chunk first has to be generated if nobody has asked for it
   * yet: 30 to 180 ms in dense ground, which on the tick is a stall for every client in the world. Neither half
   * needs the tick, but the store is not safe to read from another thread, so the inputs are taken here: the
   * hot base chunk or its stored payload if there is one, and otherwise the worker generates it from the same
   * pure materializer the encoding workers use, and the tick adopts the result so the next reader finds it hot.
   *
   * Only for a chunk and a slab above it that nobody has dug in. An edit lives in the store's delta, which the
   * tick mutates, so those few build here as they always did; see [fetchBasesOnWorker].
   */
  private fun buildDerivedOnWorker(chunk: ChunkPos): Boolean {
    val upper = chunk.copy(z = chunk.z + 1)
    if (isEdited(chunk) || isEdited(upper)) return false

    val lowerBase = workerBaseOf(chunk)
    val upperBase = workerBaseOf(upper)
    val lowerCells = structureCellsOf(chunk)
    val upperCells = structureCellsOf(upper)
    val derived = loaded.derived
    val materializer = worldService.generated.materializer

    workers.submit(
      work = {
        val cellsOf = { wanted: ChunkPos -> if (wanted == chunk) lowerCells else upperCells }
        val tile = derived.buildTile(chunk, cellsOf) { wanted ->
          when (wanted) {
            chunk -> lowerBase.voxels
            upper -> upperBase.voxels
            else -> materializer.materialize(wanted)
          }
        }
        // The sight mask in the same job: an attack reads it and must never be what builds it.
        val sight = derived.buildSight(chunk, cellsOf) { lowerBase.voxels }
        // Encoded here, so the tick only has to store it.
        Triple(tile, sight, if (lowerBase.generates) encodeBase(chunk, lowerBase.voxels) else null)
      },
      deliver = { result ->
        result.onSuccess { (tile, sight, generated) ->
          generated?.let {
            loaded.cache.adopt(chunk, it.voxels)
            encoded.put(it.encoded)
          }
          derived.finishBuild(chunk, tile, sight)
        }.onFailure {
          LOG.warn(it) { "Walkable tile of $chunk failed to build; it stays queued for the next try" }
          derived.abandonBuild(chunk)
        }
      }
    )

    return true
  }

  /**
   * Has a worker generate what is missing of [chunk] and the slab above it, and puts the build back in the queue
   * until that is there: a dug chunk is built on the tick, but it need not be generated there. False when the
   * build can go ahead now.
   */
  private fun fetchBasesOnWorker(chunk: ChunkPos): Boolean {
    // A baked chunk is stored whole and has no use for its base.
    val missing = listOf(chunk, chunk.copy(z = chunk.z + 1)).filterNot { hasBase(it) || loaded.store.isBaked(it) }
    if (missing.isEmpty()) return false

    val derived = loaded.derived
    val materializer = worldService.generated.materializer
    var isDelivered = false
    var isWaiting = false

    workers.submit(
      work = { missing.map { encodeBase(it, materializer.materialize(it)) } },
      deliver = { result ->
        isDelivered = true
        result.onSuccess { bases -> bases.forEach { takeBase(it) } }
          .onFailure { LOG.warn(it) { "The ground of dug chunk $chunk failed to generate; the next build tries again" } }
        if (isWaiting) derived.abandonBuild(chunk)
      }
    )

    // Without workers the bases are there already.
    if (isDelivered) return false

    isWaiting = true
    return true
  }

  private fun isEdited(chunk: ChunkPos): Boolean = loaded.store.isBaked(chunk) || loaded.store.deltaOf(chunk) != null

  /** One deflater and buffer per thread, reset between uses: the tick and every chunk worker deflate. */
  private val deflaters = ThreadLocal.withInitial { Deflater(settings.deflateLevel) to ByteArray(8192) }

  private fun deflate(blob: ByteArray): ByteArray {
    val (deflater, buffer) = deflaters.get()
    deflater.reset()
    deflater.setInput(blob)
    deflater.finish()

    val out = ByteArrayOutputStream(blob.size / 2 + 32)
    while (!deflater.finished()) {
      val n = deflater.deflate(buffer)
      if (n == 0) break
      out.write(buffer, 0, n)
    }
    return out.toByteArray()
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    /**
     * Chunk columns of ground heights kept for spawns, movement, weather and fire; about 8 KB each. Every view a
     * worker samples lands in here, so it has to hold many views before it pushes out ground that is in use.
     */
    private const val COLUMN_HEIGHT_CAPACITY = 4096

    private const val HEIGHTS_WITH_WORKERS = 8

    /** Column summaries of undug chunks kept for roof checks; about 32 KB each. */
    private const val BASE_SUMMARY_CAPACITY = 1024

    private const val SUMMARIES_WITH_WORKERS = 4

    // Must match TerrainPatch.ApronLow / TerrainPatch.ApronHigh in the client mesher - see the same precedent
    // for CarveBrush.MIN_RADIUS, which is pinned against client rendering assumptions the same way. The match
    // is on all three axes: the client gathers this apron vertically too, which is how a chunk draws the
    // surface at its own floor at all.
    private const val MESH_APRON_LOW = 2
    private const val MESH_APRON_HIGH = 1
  }
}
