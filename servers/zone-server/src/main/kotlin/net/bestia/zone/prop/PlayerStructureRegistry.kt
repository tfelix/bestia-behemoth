package net.bestia.zone.prop

import net.bestia.zone.cluster.Presence
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.geometry.CellSet
import java.time.Instant
import net.bestia.zone.prop.station.QueueEntry
import net.bestia.zone.prop.station.StationContents
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.geometry.Vec3L
import org.springframework.stereotype.Service
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.prop.persistence.PlayerStructure
import net.bestia.zone.prop.persistence.PlayerStructureRepository
import net.bestia.zone.util.AccountId

/** In-memory mirror of one [PlayerStructure] row, for the tick thread to read without a DB hit. */
data class StructureEntry(
  val id: Long,
  val kind: StaticEntityKind,
  val ownerMasterId: Long,
  val ownerAccountId: AccountId?,
  val position: Vec3L,
  val yaw: Float,

  /** See [PlayerStructure.totalBuildSeconds]: 0 for something already standing. */
  val totalBuildSeconds: Float = 0f,
  val remainingBuildSeconds: Float = 0f,

  /** See [PlayerStructure.burnsOutAt]. */
  val burnsOutAt: Instant? = null,

  /** A station's work queue, first entry first. */
  val queue: List<QueueEntry> = emptyList(),

  /** Item id -> amount paid into a station for its queue and not used yet. */
  val held: Map<Long, Int> = emptyMap(),

  /** The player bestia that works a station's queue, or null when its owner does. */
  val workerBestiaId: Long? = null,

  /** See [PlayerStructure.takesAnyCrafter]. */
  val takesAnyCrafter: Boolean = false,

  /** A theodolite's survey: the radius it charts, or null when it surveys nothing. */
  val surveyRadiusMetres: Int? = null,

  /** Seconds of work the survey still needs; 0 when its chart is ready to collect. */
  val surveyRemainingSeconds: Float = 0f,
  /** See [PlayerStructure.missingHp]. */
  val missingHp: Int = 0,

  /** See [PlayerStructure.repairStockHp]. */
  val repairStockHp: Int = 0,

  /** See [PlayerStructure.upgrades]. */
  val upgrades: Int = 0,

  /** Item id -> amount paid toward the next upgrade. */
  val upgradeHeld: Map<Long, Int> = emptyMap(),
  val upgradeWorkSeconds: Float = 0f,
) {

  val isUnderConstruction: Boolean
    get() {
      return totalBuildSeconds > 0f
    }

  /** A station with a queue that its owner works themself. */
  val waitsForOwner: Boolean
    get() {
      return queue.isNotEmpty() && workerBestiaId == null && !takesAnyCrafter && !isUnderConstruction
    }

  val waitsForCrafter: Boolean
    get() {
      return takesAnyCrafter && workerBestiaId == null
    }

  /** A standing mining shaft nobody works. */
  val waitsForMiner: Boolean
    get() {
      return kind == StaticEntityKind.MINING_SHAFT && workerBestiaId == null && !isUnderConstruction
    }

  /** Whether anybody can work here now. Only a campfire can stop: it has to be burning. */
  fun canWorkAt(now: Instant): Boolean {
    return burnsOutAt == null || now < burnsOutAt
  }

  /** Whether a campfire has been cold long enough to be gone. Never true for anything else. */
  fun isGoneAt(now: Instant): Boolean {
    return burnsOutAt != null && now >= burnsOutAt + Campfire.COLD_UNTIL_GONE
  }
}

/**
 * Which structures players have built, and where.
 *
 * ### Tick-thread only, in memory
 *
 * The same convention [WorldObjectDivergenceRegistry] documents, and for the same reason:
 * [WorldObjectResidencyService.materialise] runs on the tick thread and would otherwise do a database
 * query per chunk column - on a 128 km world, thousands of them per minute as players walk around, almost
 * all returning nothing. [loadAll] runs once at boot before the tick loop starts; every other method runs
 * on the tick thread, so a plain `HashMap` is correct rather than merely convenient.
 *
 * ### Durable writes without blocking the tick
 *
 * A placement or a demolition updates the map synchronously - so the next [in] sees it within the same tick -
 * and hands the row write to [AsyncJobExecutor] keyed on the structure id, whose per-key ordering means a
 * structure placed and knocked down in quick succession cannot have its writes land out of order.
 *
 * The one exception is [place], which writes *first*: an insert is the only way to learn the generated id,
 * and the id is what the caller needs to stamp onto the entity it is about to create.
 */
@Service
class PlayerStructureRegistry(
  private val repository: PlayerStructureRepository,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val worldCells: WorldCells,
) {

  /** Packed `(x, y)` chunk column -> the structures standing in it. */
  private val byColumn = HashMap<Long, MutableList<StructureEntry>>()

  private val byId = HashMap<Long, StructureEntry>()

  /** Which column each entry was indexed under, so an update can find its list without scanning them all. */
  private val columnOf = HashMap<Long, Long>()

  private val byKind = StructureGroups { it.kind }
  private val byOwner = StructureGroups { it.ownerMasterId }
  private val byWorker = StructureGroups { it.workerBestiaId }
  private val byAwaitedOwner = StructureGroups { entry -> entry.ownerMasterId.takeIf { entry.waitsForOwner } }
  private val groups = listOf(byKind, byOwner, byWorker, byAwaitedOwner)

  val size get() = byId.size

  fun `in`(chunkX: Int, chunkY: Int): List<StructureEntry> = byColumn[pack(chunkX, chunkY)] ?: emptyList()

  fun of(structureId: Long): StructureEntry? = byId[structureId]

  /** Boot only: it asks the database for a structure that is not loaded. */
  fun presenceOf(structureId: Long): Presence {
    return when {
      structureId in byId -> Presence.HERE
      repository.existsById(structureId) -> Presence.ELSEWHERE
      else -> Presence.GONE
    }
  }

  /** Every wall and floor too. What looks for a few of them asks [ofKind], [ofOwner] or [waitingForOwner]. */
  fun all(): Collection<StructureEntry> {
    return byId.values
  }

  fun ofKind(kind: StaticEntityKind): Collection<StructureEntry> {
    return byKind.of(kind)
  }

  fun ofOwner(masterId: Long): Collection<StructureEntry> {
    return byOwner.of(masterId)
  }

  /** The stations whose queue [masterId] works themself. */
  fun waitingForOwner(masterId: Long): Collection<StructureEntry> {
    return byAwaitedOwner.of(masterId)
  }

  /**
   * Indexes a new structure, returning the entry the caller should stamp onto the world, and writes its row behind
   * like every other write here. The row mints its own id, so the entry has it at once without asking the database
   * on the tick.
   */
  fun place(
    kind: StaticEntityKind,
    ownerMasterId: Long,
    ownerAccountId: AccountId,
    position: Vec3L,
    yaw: Float,
    chunkX: Int,
    chunkY: Int,

    /** Non-zero to record a construction site rather than a finished structure. */
    buildSeconds: Float = 0f
  ): StructureEntry {
    val row = PlayerStructure(
      kind = kind,
      ownerMasterId = ownerMasterId,
      ownerAccountId = ownerAccountId,
      x = position.x,
      y = position.y,
      z = position.z,
      yaw = yaw,
      chunkX = chunkX,
      chunkY = chunkY,
      totalBuildSeconds = buildSeconds,
      remainingBuildSeconds = buildSeconds,
      storage = if (kind == StaticEntityKind.CHEST) ItemContainer(ItemContainer.Type.STORAGE) else null
    )

    val entry = StructureEntry(row.id, kind, ownerMasterId, ownerAccountId, position, yaw, buildSeconds, buildSeconds)
    index(chunkX, chunkY, entry)
    // On the structure's own key, ahead of every later write to it.
    asyncJobExecutor.submit(row.id) {
      repository.save(row)
    }

    return entry
  }

  /**
   * Records how much work a site still owes, so a restart resumes rather than restarts it.
   *
   * Called on a cadence rather than per tick - see [ConstructionSystem]. The in-memory entry is replaced
   * synchronously because [PlayerStructureSource] reads it in the same tick a site may finish in.
   */
  fun updateProgress(structureId: Long, remainingSeconds: Float) {
    val current = byId[structureId] ?: return
    reindex(current.copy(remainingBuildSeconds = remainingSeconds))

    asyncJobExecutor.submit(structureId) {
      repository.findById(structureId).ifPresent { row ->
        row.remainingBuildSeconds = remainingSeconds
        repository.save(row)
      }
    }
  }

  /** Records when a campfire runs out of wood, so a restart keeps the fire it had. */
  fun setBurnsOutAt(structureId: Long, burnsOutAt: Instant) {
    val current = byId[structureId] ?: return
    reindex(current.copy(burnsOutAt = burnsOutAt))

    asyncJobExecutor.submit(structureId) {
      repository.findById(structureId).ifPresent { row ->
        row.burnsOutAt = burnsOutAt
        repository.save(row)
      }
    }
  }

  /** Replaces a station's queue and what it holds, in memory now and in its row afterwards. */
  fun setStationContents(structureId: Long, queue: List<QueueEntry>, held: Map<Long, Int>) {
    val current = byId[structureId] ?: return
    reindex(current.copy(queue = queue, held = held.filterValues { it > 0 }))

    asyncJobExecutor.submit(structureId) {
      repository.findById(structureId).ifPresent { row ->
        row.stationQueue = StationContents.encodeQueue(queue)
        row.stationHeld = StationContents.encodeHeld(held)
        repository.save(row)
      }
    }
  }

  fun setWorker(structureId: Long, workerBestiaId: Long?) {
    val current = byId[structureId] ?: return
    reindex(current.copy(workerBestiaId = workerBestiaId))

    asyncJobExecutor.submit(structureId) {
      repository.findById(structureId).ifPresent { row ->
        row.workerBestiaId = workerBestiaId
        repository.save(row)
      }
    }
  }

  fun setTakesAnyCrafter(structureId: Long, takesAnyCrafter: Boolean) {
    val current = byId[structureId] ?: return
    reindex(current.copy(takesAnyCrafter = takesAnyCrafter))

    asyncJobExecutor.submit(structureId) {
      repository.findById(structureId).ifPresent { row ->
        row.takesAnyCrafter = takesAnyCrafter
        repository.save(row)
      }
    }
  }

  /** Records damage and repair stock; called on a cadence rather than per hit. */
  fun setWear(structureId: Long, missingHp: Int, repairStockHp: Int) {
    val current = byId[structureId] ?: return
    if (current.missingHp == missingHp && current.repairStockHp == repairStockHp) return
    reindex(current.copy(missingHp = missingHp, repairStockHp = repairStockHp))

    asyncJobExecutor.submit(structureId) {
      repository.findById(structureId).ifPresent { row ->
        row.missingHp = missingHp
        row.repairStockHp = repairStockHp
        repository.save(row)
      }
    }
  }

  /**
   * Records an upgrade's progress in memory, and in its row when [store] is set: work goes on every tick, so a worker
   * stores it only now and then.
   */
  fun setUpgrade(structureId: Long, upgrades: Int, held: Map<Long, Int>, workSeconds: Float, store: Boolean = true) {
    val current = byId[structureId] ?: return
    reindex(current.copy(upgrades = upgrades, upgradeHeld = held.filterValues { it > 0 }, upgradeWorkSeconds = workSeconds))
    if (!store) return

    asyncJobExecutor.submit(structureId) {
      repository.findById(structureId).ifPresent { row ->
        row.upgrades = upgrades
        row.upgradeHeld = StationContents.encodeHeld(held)
        row.upgradeWorkSeconds = workSeconds
        repository.save(row)
      }
    }
  }

  /** Starts, advances or ends ([radiusMetres] null) a theodolite's survey. */
  fun setSurvey(structureId: Long, radiusMetres: Int?, remainingSeconds: Float) {
    val current = byId[structureId] ?: return
    reindex(current.copy(surveyRadiusMetres = radiusMetres, surveyRemainingSeconds = remainingSeconds))

    asyncJobExecutor.submit(structureId) {
      repository.findById(structureId).ifPresent { row ->
        row.surveyRadiusMetres = radiusMetres
        row.surveyRemainingSeconds = radiusMetres?.let { remainingSeconds }
        repository.save(row)
      }
    }
  }

  /** The owner's camp chest standing next to [station], which pays its queue; null without one. */
  fun chestBeside(station: StructureEntry): StructureEntry? {
    return ofOwner(station.ownerMasterId)
      .filter { it.kind == StaticEntityKind.CHEST && !it.isUnderConstruction }
      .filter { it.position.distance(station.position) <= PlayerStructureService.RANGE_TILES }
      .minByOrNull { it.position.distance(station.position) }
  }

  /** The station [playerBestiaId] works at, if any. */
  fun workplaceOf(playerBestiaId: Long): StructureEntry? {
    return byWorker.of(playerBestiaId).firstOrNull()
  }

  /**
   * Turns a site into a standing structure. Idempotent, and a no-op for one that was never a site.
   *
   * [settledPosition] is where the site actually ended up, which is not always where it was placed: a site is
   * an ordinary entity, so `ChunkStreamSystem.groundNewcomers` snaps the z the client guessed. Writing it back
   * is what keeps the finished prop from standing at the guess.
   */
  fun finish(structureId: Long, settledPosition: Vec3L) {
    val current = byId[structureId] ?: return
    if (!current.isUnderConstruction) return

    reindex(current.copy(position = settledPosition, totalBuildSeconds = 0f, remainingBuildSeconds = 0f))

    asyncJobExecutor.submit(structureId) {
      repository.findById(structureId).ifPresent { row ->
        row.z = settledPosition.z
        row.totalBuildSeconds = 0f
        row.remainingBuildSeconds = 0f
        repository.save(row)
      }
    }
  }

  /** Every site still owing work, for the boot path that puts them back into the world. */
  fun underConstruction(): List<StructureEntry> {
    return byId.values.filter { it.isUnderConstruction }
  }

  /**
   * Forgets a structure and deletes its row. No-op for an id that is not indexed, which is what makes a
   * double demolition harmless.
   */
  fun remove(structureId: Long, chunkX: Int, chunkY: Int) {
    val column = pack(chunkX, chunkY)
    byColumn[column]?.removeIf { it.id == structureId }
    if (byColumn[column]?.isEmpty() == true) byColumn.remove(column)

    columnOf.remove(structureId)
    val removed = byId.remove(structureId) ?: return
    regroup(removed, null)

    asyncJobExecutor.submit(structureId) { repository.deleteById(structureId) }
  }

  /** Forgets structures that stand on in another node's world. Their rows stay, unlike after [remove]. */
  fun forget(structureIds: Collection<Long>) {
    for (structureId in structureIds) {
      byId.remove(structureId)?.let { regroup(it, null) }
      val column = columnOf.remove(structureId) ?: continue
      byColumn[column]?.removeIf { it.id == structureId }
      if (byColumn[column]?.isEmpty() == true) byColumn.remove(column)
    }
  }

  /** A structure as it was read from its row, before this registry knows it. */
  class Saved(val chunkX: Int, val chunkY: Int, val entry: StructureEntry)

  /** The structures that stand in [cells]. Boot-time only, before the tick loop starts - see the class note. */
  fun loadWithin(cells: CellSet) {
    take(readWithin(cells))

    LOG.info { "Loaded ${byId.size} player structure(s) across ${byColumn.size} chunk column(s)" }
  }

  /** Off the tick: this asks the database. [take] the result on the tick. */
  fun readWithin(cells: CellSet): List<Saved> {
    return rowsWithin(cells).map { row ->
      val entry = StructureEntry(
        row.id, row.kind, row.ownerMasterId, row.ownerAccountId, Vec3L(row.x, row.y, row.z), row.yaw,
        row.totalBuildSeconds, row.remainingBuildSeconds, row.burnsOutAt,
        StationContents.decodeQueue(row.stationQueue), StationContents.decodeHeld(row.stationHeld),
        row.workerBestiaId, row.takesAnyCrafter, row.surveyRadiusMetres, row.surveyRemainingSeconds ?: 0f,
        row.missingHp, row.repairStockHp, row.upgrades, StationContents.decodeHeld(row.upgradeHeld),
        row.upgradeWorkSeconds,
      )
      Saved(row.chunkX, row.chunkY, entry)
    }
  }

  fun take(saved: List<Saved>) {
    saved.forEach { index(it.chunkX, it.chunkY, it.entry) }
  }

  private fun rowsWithin(cells: CellSet): List<PlayerStructure> {
    return when (cells) {
      CellSet.All -> repository.findAll()
      is CellSet.Of -> cells.cells.flatMap { cell ->
        val columns = worldCells.columnsOf(cell)
        repository.findAllByChunkXBetweenAndChunkYBetween(
          columns.xs.first, columns.xs.last, columns.ys.first, columns.ys.last
        )
      }
    }
  }

  /** Swaps an entry for an updated copy of itself, in every map, leaving its column unchanged. */
  private fun reindex(entry: StructureEntry) {
    regroup(byId.put(entry.id, entry), entry)

    val column = columnOf[entry.id] ?: return
    byColumn[column]?.replaceAll { if (it.id == entry.id) entry else it }
  }

  private fun index(chunkX: Int, chunkY: Int, entry: StructureEntry) {
    val column = pack(chunkX, chunkY)
    byColumn.getOrPut(column) { mutableListOf() }.add(entry)
    regroup(byId.put(entry.id, entry), entry)
    columnOf[entry.id] = column
  }

  private fun regroup(old: StructureEntry?, new: StructureEntry?) {
    groups.forEach { it.replace(old, new) }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    fun pack(x: Int, y: Int): Long = (x.toLong() shl 32) or (y.toLong() and 0xFFFFFFFFL)
  }
}
