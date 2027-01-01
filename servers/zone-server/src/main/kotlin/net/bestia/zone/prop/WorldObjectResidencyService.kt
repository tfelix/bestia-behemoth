package net.bestia.zone.prop

import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.aoi.AoiLayer
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.GrowthStage
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.InsideBuilding
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.PropVitality
import net.bestia.zone.entity.ecs.StaticSync
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.entity.ecs.WorldObjectIdentity
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.ChunkFanOut
import net.bestia.zone.prop.chest.ChestStorages
import net.bestia.zone.script.ecs.ScriptComponent
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.residency.ChunkResidency
import net.bestia.zone.world.stream.ChunkStaticEntitiesSMSG
import net.bestia.zone.world.stream.ChunkSubscriptionService
import net.bestia.zone.world.stream.ChunkWorkers
import net.bestia.zone.world.stream.StaticEntityRemovedSMSG
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service
import java.time.Clock
import net.bestia.zone.util.inClassNameOrder

/**
 * Which static entities exist right now, and which chunk each of them belongs to.
 *
 * ### The rule
 *
 * A chunk column's generated props exist while at least one client holds terrain for that column or a gatherer
 * works it (see [holdArea]), and not otherwise. On a 128 km world there are on the order of a million tree props;
 * the ECS holds the few thousand standing on ground somebody can see. Player structures follow [ChunkResidency]
 * instead, which simulation anchors hold too - see [WorldObjectScope]. Each scope is one [Layer].
 *
 * ### Nothing here is a cache
 *
 * A column that leaves every view is *destroyed*, and when it comes back it is built again from
 * `propsIn` plus whatever divergence is stored - not restored from anything held here. So there is no cached
 * copy that can go stale against the generator, and the server is always re-sending rather than trusting that
 * a client remembers.
 *
 * **What makes that safe is that a prop's entity id is ephemeral.** A re-materialised tree gets a fresh
 * snowflake. Nothing may hold a long-lived reference to one, and anything that has to survive the column
 * leaving the view is keyed on `WorldObjectIdentity.propId` instead - which is why [net.bestia.zone.prop.persistence.WorldObjectDivergence] is
 * keyed on the propId and not on an entity id. Keyed on the id, re-sending would silently orphan every row.
 *
 * ### Refcounted by column, not by chunk
 *
 * [ChunkSubscriptionService] and [ChunkResidency] address a *slab*, so a column with three held slabs fires the
 * first-holder callback three times and the last-holder callback three times. A static entity stands on
 * the surface and belongs to the column, so this counts holders per column and materialises on the first and
 * releases on the last. Without that, walking through a cave would delete the trees overhead.
 *
 * ### Tick thread only
 *
 * Every method mutates the ECS or the interest index. The subscription callbacks fire while systems are
 * iterating, so they only enqueue - [WorldObjectResidencySystem] drains under a budget.
 */
@Service
class WorldObjectResidencyService(
  foundSources: List<WorldObjectSource>,
  private val kinds: PropKindRegistry,
  private val aoi: EntityAOIService,
  private val fanOut: ChunkFanOut,
  private val worldService: WorldService,
  private val divergence: WorldObjectDivergenceRegistry,
  private val subscriptions: ChunkSubscriptionService,
  residency: ChunkResidency,
  private val chests: ChestStorages,
  private val clock: Clock = Clock.systemUTC(),
  private val workers: ChunkWorkers = ChunkWorkers(pool = null),
  private val nanoTime: () -> Long = System::nanoTime,
) {

  private val sources = foundSources.inClassNameOrder()

  private val viewed = Layer(sourcesOf(WorldObjectScope.VIEWED), emptyColumnIsFree = false)

  /** Only a column with something on it costs budget, or 512 anchors would queue for minutes at four columns a tick. */
  private val simulated = Layer(sourcesOf(WorldObjectScope.SIMULATED), emptyColumnIsFree = true)

  private val layers = listOf(viewed, simulated)

  /** Voxels per chunk edge, for turning a world position into a chunk-local one. */
  private val chunkSize: Int get() = worldService.config.chunkSize

  /**
   * The lattice version a freshly materialised prop is stamped with - `pipelineVersion`, not
   * `ChunkMaterializer.VERSION` alone, because a pure params retune (`VegetationParams.cellSize`, the POI
   * catalogue) never bumps that hand-incremented counter but does fold into this one via
   * `WorldParams.chunkTierVersion` and every stage's `paramsVersion`. See [net.bestia.zone.prop.persistence.WorldObjectDivergence]'s KDoc.
   */
  private val latticeVersion: Long get() = worldService.record.pipelineVersion

  /**
   * Column -> accounts that hold its terrain and have not been told what stands on it.
   *
   * Keyed by column so a batch is encoded **once** however many accounts are waiting for it, which is
   * `ChunkFanOut`'s whole contract. Entries survive a tick: a column can be held before it is materialised -
   * the terrain goes out at order 45 and the entities appear at 46 - so a waiter whose column is not resident
   * yet simply waits for the next drain.
   */
  private val awaitingBatch = HashMap<Long, MutableSet<Long>>()

  /** Buildings lost since the last drain, whose furniture still stands. */
  private val lostBuildings = HashSet<Long>()

  init {
    subscriptions.onFirstSubscriber { chunk -> viewed.hold(columnOf(chunk)) }
    subscriptions.onLastSubscriber { chunk -> viewed.release(columnOf(chunk)) }

    // Skipped without a source, which would only queue every simulated column for nothing.
    if (simulated.sources.isNotEmpty()) {
      residency.onFirstHolder { chunk -> simulated.hold(columnOf(chunk)) }
      residency.onLastHolder { chunk -> simulated.release(columnOf(chunk)) }
    }

    // Every recipient, not only the first: the second player into a wood gets no first-subscriber callback
    // and still has to be told about the trees.
    subscriptions.onChunkSent { accountId, chunk ->
      awaitingBatch.getOrPut(columnOf(chunk)) { HashSet() }.add(accountId)
    }

    divergence.onDepleted { propId, entry -> if (entry.kind.isBuilding) lostBuildings.add(propId) }
  }

  val residentColumns get() = viewed.resident.size + simulated.resident.keys.count { it !in viewed.resident }
  val residentEntities get() = layers.sumOf { layer -> layer.resident.values.sumOf { it.size } }
  val pending
    get() = layers.sumOf { it.pendingLoad.size + it.pendingRelease.size + it.asked.size + it.answered.size } + lostBuildings.size

  /**
   * Columns whose holders have the terrain but have not yet been told what stands on it.
   *
   * Separate from [pending] because the two can move independently, and the case where they do is the ordinary
   * one: the second player into a wood is served a column somebody else already materialised, so nothing is
   * queued to load or release and there is still a batch owed. A drain gated on [pending] alone never flushes it.
   */
  val awaitingBatches get() = awaitingBatch.size

  /**
   * Materialises up to [budget] queued columns and releases up to [budget] more.
   *
   * Budgeted for the reason `ChunkStreamConfig.chunksPerTickPerPlayer` is: a login queues a whole view volume
   * at once, and `EcsWorld.departNow` walks *every* component store per entity - about fifty of them - so an
   * unbudgeted mass release is measured in whole ticks.
   *
   * @param limit a layer goes on past [budget] up to this many columns while the drain has taken less than
   *   [SPARE_NANOS]. All players share the drain, so a fixed number alone would serve only a few of them.
   * @return how many columns were materialised and released
   */
  fun drain(world: World, budget: Int, limit: Int = budget): Pair<Int, Int> {
    var loaded = 0
    var released = 0
    val allowance = Allowance(budget, limit, until = nanoTime() + SPARE_NANOS)

    clearLostBuildings(world)
    for (layer in layers) {
      loaded += drainLoads(world, layer, allowance)
      released += drainReleases(world, layer, allowance)
    }

    // After both, so a column materialised this tick is announced in the same tick its terrain was, and one
    // released this tick is not announced at all.
    //
    // **Deferred, because `materialise` above cannot have attached its components yet.** This drain runs from
    // inside `WorldObjectResidencySystem.update`, so `World.iterating` is set and every `add` in `materialise`
    // is queued rather than applied - and [flushBatches] reads `PropPose` and `StaticVisual` back off the
    // entities to build the batch. Reading them in this call therefore found nothing on any of them and sent
    // an *empty* batch for every column in the world, which a client cannot tell from ground that genuinely
    // has nothing on it. `defer` appends to the same queue the adds went into, so it runs after them; off the
    // tick thread (tests calling `drain` directly) it simply runs now.
    world.defer { flushBatches(world) }

    return loaded to released
  }

  private fun clearLostBuildings(world: World) {
    if (lostBuildings.isEmpty()) return

    val orphans = ArrayList<Long>()
    world.each(InsideBuilding::class) { id, inside -> if (inside.buildingId in lostBuildings) orphans.add(id) }
    lostBuildings.clear()

    orphans.forEach { remove(world, it) }
  }

  private inner class Allowance(private val budget: Int, val limit: Int, private val until: Long) {

    fun covers(columnsDone: Int): Boolean {
      return columnsDone < budget || (columnsDone < limit && nanoTime() - until < 0)
    }
  }

  private fun drainLoads(world: World, layer: Layer, allowance: Allowance): Int {
    var loaded = 0
    while (allowance.covers(loaded)) {
      val column = layer.answered.keys.firstOrNull()
      if (column == null) {
        if (!askWorkerAboutNextColumn(layer, allowance.limit)) break
        continue
      }

      val generated = layer.answered.remove(column) ?: emptyList()
      val spawned = materialise(world, layer, column, generated)
      if (spawned > 0 || !layer.emptyColumnIsFree) loaded++
    }
    return loaded
  }

  /**
   * The generator's props of a column cost a pass over its heightfield and every feature near it, far more than
   * a tick can spare when a crowd walks into new ground. That part reads the generated world alone, so a chunk
   * worker does it and the tick spawns from the answer.
   *
   * @return false when nothing is queued or [limit] columns are with the workers already
   */
  private fun askWorkerAboutNextColumn(layer: Layer, limit: Int): Boolean {
    if (layer.asked.size >= limit) return false
    val column = layer.pendingLoad.firstOrNull() ?: return false
    layer.pendingLoad.remove(column)

    val chunk = ChunkPos(unpackX(column), unpackY(column), 0)
    val sources = layer.offTickSources
    layer.asked.add(column)

    workers.submit(
      work = { sources.flatMap { it.sitesIn(chunk) } },
      deliver = { result ->
        // Released meanwhile: the answer is nobody's, and a new hold asks again.
        if (layer.asked.remove(column)) {
          result.onSuccess { layer.answered[column] = it }.onFailure {
            LOG.warn(it) { "Props of column $chunk could not be worked out; it is queued again" }
            layer.pendingLoad.add(column)
          }
        }
      }
    )

    return true
  }

  private fun drainReleases(world: World, layer: Layer, allowance: Allowance): Int {
    var released = 0
    while (allowance.covers(released) && layer.pendingRelease.isNotEmpty()) {
      val column = layer.pendingRelease.first()
      layer.pendingRelease.remove(column)
      val destroyed = dematerialise(world, layer, column)
      if (destroyed > 0 || !layer.emptyColumnIsFree) released++
    }
    return released
  }

  /**
   * Tells each waiting account what stands in the columns it now holds.
   *
   * One encode per column regardless of how many accounts are waiting - thirty players walking into the same
   * wood cost one serialisation between them, which is the reason this goes through [ChunkFanOut] rather than
   * the ordinary per-recipient send path.
   */
  private fun flushBatches(world: World) {
    if (awaitingBatch.isEmpty()) return

    val columns = awaitingBatch.keys.toList()

    for (column in columns) {
      // Waits for the viewed layer only: it follows exactly the clients that wait. A simulated column that lands
      // later announces itself again in [materialise].
      val generated = viewed.resident[column] ?: continue
      val ids = generated + (simulated.resident[column] ?: EMPTY)
      val accounts = awaitingBatch.remove(column) ?: continue
      if (accounts.isEmpty()) continue

      val chunkX = unpackX(column)
      val chunkY = unpackY(column)

      // An empty column still gets a message. It is twelve bytes and it is what tells a client "this ground
      // has nothing on it" rather than "the batch has not arrived yet", which are different states for
      // anything that wants to know whether it can start drawing.
      val entries = ArrayList<ChunkStaticEntitiesSMSG.Entry>(ids.size)

      with(world) {
        for (id in ids) {
          val pose = get(id, PropPose::class) ?: continue
          val visual = get(id, StaticVisual::class) ?: continue
          val owner = get(id, PlayerStructureIdentity::class)

          entries.add(
            ChunkStaticEntitiesSMSG.Entry(
              entityId = id,
              kind = visual.kind,
              variant = visual.variant,
              localX = (pose.position.x - chunkX.toLong() * chunkSize).toInt(),
              localY = (pose.position.y - chunkY.toLong() * chunkSize).toInt(),
              z = pose.position.z.toInt(),
              heightDm = drawnHeightDm(visual),
              yawCentiradians = Math.round(pose.yaw * 100f),
              halfLengthDm = visual.halfLengthDm,
              halfWidthDm = visual.halfWidthDm,
              growth = visual.growth,
              ownerMasterId = owner?.ownerMasterId ?: 0L
            )
          )
        }
      }

      fanOut.fanOut(accounts, ChunkStaticEntitiesSMSG(ChunkPos(chunkX, chunkY, 0), entries))
    }
  }

  /** A growing tree's own height. The visual keeps the grown tree's, which is what its stump is scaled by. */
  private fun drawnHeightDm(visual: StaticVisual): Int {
    val size = kinds.of(visual.kind).regrowth?.sizeOf(visual.growth) ?: return visual.heightDm
    return Math.round(visual.heightDm * size).toInt()
  }

  /**
   * Keeps the generated props of every column the circle touches resident as though a client held it, so a
   * gatherer works them with nobody watching. Each call is one more hold, undone by [releaseArea].
   */
  fun holdArea(center: Vec3L, radius: Long) {
    columnsTouching(center, radius).forEach(viewed::hold)
  }

  fun releaseArea(center: Vec3L, radius: Long) {
    columnsTouching(center, radius).forEach(viewed::release)
  }

  private fun columnsTouching(center: Vec3L, radius: Long): List<Long> {
    val size = chunkSize.toLong()
    val columns = ArrayList<Long>()

    for (chunkX in Math.floorDiv(center.x - radius, size)..Math.floorDiv(center.x + radius, size)) {
      for (chunkY in Math.floorDiv(center.y - radius, size)..Math.floorDiv(center.y + radius, size)) {
        // The column's point nearest the centre, so a corner column the circle misses stays unloaded.
        val nearest = Vec3L(
          center.x.coerceIn(chunkX * size, chunkX * size + size - 1),
          center.y.coerceIn(chunkY * size, chunkY * size + size - 1),
          center.z
        )
        if (nearest.distance(center) <= radius) columns.add(pack(chunkX.toInt(), chunkY.toInt()))
      }
    }

    return columns
  }

  /** The entities of one column, for the sync channel to batch. Empty when the column is not resident. */
  fun entitiesIn(chunkX: Int, chunkY: Int): LongArray {
    val column = pack(chunkX, chunkY)
    val generated = viewed.resident[column] ?: EMPTY
    val built = simulated.resident[column] ?: EMPTY

    if (built.isEmpty()) return generated
    if (generated.isEmpty()) return built
    return generated + built
  }

  /**
   * Takes one resident static entity out of the world and tells the column's holders it is gone.
   *
   * ### The synchronous prune is not tidiness
   *
   * [flushBatches] runs from `world.defer` inside [drain] at order 46, so it is already sitting in the
   * deferred queue when a system at a later order queues a `destroy`. A caller that only destroyed would
   * therefore let a client served this column in the same tick receive the removal *first* and a batch that
   * still lists the entity *second* - and then draw a prop nobody can ever pick up. Removing it from
   * its layer here means the batch that goes out later in the same tick has already forgotten it.
   *
   * The message is an optimisation, not the mechanism. [flushBatches] rebuilds a column from the live
   * entities and [materialise] re-runs [stageOf], so a lost removal converges the next time the column
   * reloads. Nothing may be built on this arriving.
   *
   * @return false if [entityId] was not a resident static entity, which callers treat as "already gone"
   */
  fun remove(world: World, entityId: Long): Boolean {
    val pose = world.get(entityId, PropPose::class) ?: return false

    val chunkX = Math.floorDiv(pose.position.x, chunkSize.toLong()).toInt()
    val chunkY = Math.floorDiv(pose.position.y, chunkSize.toLong()).toInt()
    val column = pack(chunkX, chunkY)

    val layer = layerHolding(column, entityId) ?: return false

    // A shorter array rather than a tombstone: collection is rare next to materialising a column, and every
    // other reader of `resident` treats it as exactly "the entities standing here".
    layer.resident[column] = layer.resident.getValue(column).filter { it != entityId }.toLongArray()

    aoi.removeEntityPosition(entityId)
    world.destroy(entityId)

    fanOut.fanOut(
      subscriptions.subscribersOfColumn(chunkX, chunkY),
      StaticEntityRemovedSMSG(ChunkPos(chunkX, chunkY, 0), entityId)
    )

    return true
  }

  /** @return how many entities it spawned */
  private fun materialise(world: World, layer: Layer, column: Long, generated: List<WorldObjectSite>): Int {
    if (layer.resident.containsKey(column)) return 0

    val chunk = ChunkPos(unpackX(column), unpackY(column), 0)
    val sites = (generated + layer.tickSources.flatMap { it.sitesIn(chunk) })
      .filter { stageOf(it.buildingId) != null }
      .mapNotNull { site -> stageOf(site.propId)?.let { site to it } }

    if (sites.isEmpty()) {
      // Recorded as resident anyway, so a chunk with no trees on it is not re-asked on every tick it is held.
      layer.resident[column] = EMPTY
      return 0
    }

    val ids = LongArray(sites.size)

    sites.forEachIndexed { i, (site, growth) -> ids[i] = spawn(world, site, growth) }

    layer.resident[column] = ids

    // A client may hold the column already and have had a batch without these: a station drained a tick after
    // the trees around it.
    announce(column)

    return ids.size
  }

  /**
   * Brings one site into the world and into the interest index. Shared by [materialise] and [placeNow] so a
   * player-built station is assembled exactly the way a generated tree is - a second copy of this would be
   * the place a new prop component silently failed to appear on half the props.
   */
  private fun spawn(world: World, site: WorldObjectSite, growth: GrowthStage = GrowthStage.GROWN): Long {
    val spec = kinds.of(site.kind)
    val size = spec.regrowth?.sizeOf(growth) ?: 1.0

    val id = world.createEntity { id ->
      add(id, PropPose(site.position, site.yaw))
      add(
        id,
        StaticVisual(
          site.kind, site.variant % spec.variants, site.heightDm,
          site.halfLengthDm, site.halfWidthDm, growth
        )
      )
      add(id, PropVitality(Math.round(spec.maxHp * size).toInt().coerceAtLeast(1)))
      add(id, WorldObjectIdentity(site.propId, latticeVersion))
      // Only for something a player built, so a tree carries no half-empty second identity.
      if (site.structureId != 0L) add(id, PlayerStructureIdentity(site.structureId, site.ownerAccountId, site.ownerMasterId))
      if (site.buildingId != 0L) add(id, InsideBuilding(site.buildingId))
      spec.script?.let { add(id, ScriptComponent(it)) }
      if (site.kind == StaticEntityKind.CHEST) chests.furnish(this, id, site.structureId)
      add(id, StaticSync)
    }

    // Straight into the interest index rather than through the dirty-Position path, which is the only other
    // way in: `ZoneEngine` inserts from its dirty-`Position` loop, and a static entity is deliberately not in
    // the `Position` store. Being *findable* by an area query and being *synced* per component are
    // independent, and a fireball has to find a tree.
    aoi.setEntityPosition(id, site.position, AoiLayer.STATIC)

    return id
  }

  /**
   * Adds a player structure or a mana scar to a column that is *already resident*, and re-announces that column
   * to every client holding it.
   *
   * For something built while a client or a bestia is near. A placement writes its durable row first, so a column
   * nobody holds needs nothing here - it will be built from the row the next time somebody walks up to it, and
   * this returns null to say so.
   *
   * The re-announcement is a whole-column batch rather than a "one entity appeared" message, because there is
   * no such message and adding one would be the wrong shape: `StaticEntityRenderer.Apply` replaces a column
   * outright, so a batch is idempotent while an incremental add would have to be exactly-once.
   *
   * @return the new entity's id, or null when the column is not resident
   */
  fun placeNow(world: World, site: WorldObjectSite): Long? {
    require(site.structureId != 0L || site.kind.isLeftByMana) {
      "Only a player structure, a mana scar or a seal stone is placed at runtime, and it is $site"
    }

    val chunkX = Math.floorDiv(site.position.x, chunkSize.toLong()).toInt()
    val chunkY = Math.floorDiv(site.position.y, chunkSize.toLong()).toInt()
    val column = pack(chunkX, chunkY)

    // A structure is simulated, a scar or seal stone only seen, so each joins the layer its source belongs to.
    val layer = if (site.kind.isLeftByMana) viewed else simulated
    val ids = layer.resident[column] ?: return null

    val id = spawn(world, site)
    layer.resident[column] = ids + id

    // Queued rather than sent: `flushBatches` reads the components back off the entity, and the `add`s above
    // are still in the deferred queue while a system is iterating. The next drain runs after them.
    announce(column)

    return id
  }

  /**
   * Swaps the resident prop [entityId] for the same site at stage [growth], and re-announces its column.
   *
   * A new entity rather than a changed one, because the old one may be dying: a felled tree is destroyed by
   * `DeathSystem` later in the same tick. The destroy here comes first, which is harmless, and drops the
   * old id from the interest index at once.
   *
   * @return the new entity's id, or null when [entityId] is not a resident prop
   */
  fun replace(world: World, entityId: Long, growth: GrowthStage): Long? {
    val pose = world.get(entityId, PropPose::class) ?: return null
    val visual = world.get(entityId, StaticVisual::class) ?: return null
    val identity = world.get(entityId, WorldObjectIdentity::class) ?: return null

    val site = WorldObjectSite(
      kind = visual.kind,
      propId = identity.propId,
      position = pose.position,
      variant = visual.variant,
      heightDm = visual.heightDm,
      yaw = pose.yaw,
      halfLengthDm = visual.halfLengthDm,
      halfWidthDm = visual.halfWidthDm
    )

    return respawn(world, entityId, site, growth)
  }

  /**
   * Swaps the resident prop [entityId] for what its generated [site] says stands there now, such as a fallen idol
   * raised again, and re-announces its column.
   *
   * @return the new entity's id, or null when [entityId] is not a resident prop
   */
  fun swap(world: World, entityId: Long, site: WorldObjectSite): Long? {
    return respawn(world, entityId, site, GrowthStage.GROWN)
  }

  private fun respawn(world: World, entityId: Long, site: WorldObjectSite, growth: GrowthStage): Long? {
    val pose = world.get(entityId, PropPose::class) ?: return null
    val chunkX = Math.floorDiv(pose.position.x, chunkSize.toLong()).toInt()
    val chunkY = Math.floorDiv(pose.position.y, chunkSize.toLong()).toInt()
    val column = pack(chunkX, chunkY)

    val layer = layerHolding(column, entityId) ?: return null

    val replacement = spawn(world, site, growth)
    layer.resident[column] = layer.resident.getValue(column).filter { it != entityId }.toLongArray() + replacement

    aoi.removeEntityPosition(entityId)
    world.destroy(entityId)

    // A whole-column batch, as placeNow sends, so a client draws the stump and stops drawing the tree at once.
    announce(column)

    return replacement
  }

  /**
   * What a generated site stands as now, or null if nothing stands there.
   *
   * No recorded divergence is the grown prop. A growing tree stands at its stage, even when its next stage is
   * overdue - growing it on is [TreeRegrowthSystem]'s job. A temporary depletion whose clock has passed is evicted
   * right here, since a chunk becoming resident is exactly the moment anyone would notice it grew back. A
   * terminal one (`resumeAt == null` - a claimed POI, a mined-out crystal) never stands again.
   */
  private fun stageOf(propId: Long): GrowthStage? {
    val entry = divergence.of(propId) ?: return GrowthStage.GROWN
    entry.growth?.let { return it }

    val resumeAt = entry.resumeAt ?: return null
    if (resumeAt.isAfter(clock.instant())) return null

    divergence.evictRegrown(propId)
    return GrowthStage.GROWN
  }

  /** @return how many entities it destroyed */
  private fun dematerialise(world: World, layer: Layer, column: Long): Int {
    val ids = layer.resident.remove(column)

    // A client that lost the terrain will discard the column's contents anyway, so a batch for it now would
    // describe entities that are about to stop existing.
    if (column !in viewed.resident) awaitingBatch.remove(column)

    if (ids == null) return 0

    for (id in ids) {
      aoi.removeEntityPosition(id)
      world.destroy(id)
    }

    return ids.size
  }

  /** Queues a whole-column batch for every client holding the column. */
  private fun announce(column: Long) {
    val holders = subscriptions.subscribersOfColumn(unpackX(column), unpackY(column))

    // An entry nobody holds would never flush: the batch waits for the viewed layer, which only clients load.
    if (holders.isEmpty()) return

    awaitingBatch.getOrPut(column) { HashSet() }.addAll(holders)
  }

  private fun layerHolding(column: Long, entityId: Long): Layer? {
    return layers.firstOrNull { it.resident[column]?.contains(entityId) == true }
  }

  private fun sourcesOf(scope: WorldObjectScope): List<WorldObjectSource> {
    return sources.filter { it.scope == scope }
  }

  private fun columnOf(chunk: ChunkPos) = pack(chunk.x, chunk.y)

  /**
   * The entities of the sources that share one [WorldObjectScope], and the columns queued to change.
   *
   * @property emptyColumnIsFree a column with nothing on it costs no drain budget
   */
  private class Layer(val sources: List<WorldObjectSource>, val emptyColumnIsFree: Boolean) {

    /** Packed `(x, y)` chunk column -> the entities standing in it. */
    val resident = HashMap<Long, LongArray>()

    /** Packed column -> how many held slabs of it there are. See the class note. */
    private val holders = HashMap<Long, Int>()

    val pendingLoad = LinkedHashSet<Long>()
    val pendingRelease = LinkedHashSet<Long>()

    val offTickSources = sources.filter { it.readsGeneratedWorldOnly }
    val tickSources = sources.filter { !it.readsGeneratedWorldOnly }

    /** Columns a chunk worker is working out, and the answers the tick has not spawned from yet. */
    val asked = HashSet<Long>()
    val answered = LinkedHashMap<Long, List<WorldObjectSite>>()

    fun hold(column: Long) {
      val count = (holders[column] ?: 0) + 1
      holders[column] = count

      if (count == 1) {
        // A column can be released and re-held inside one tick - a teleport does exactly that, since a `reset`
        // manifest withdraws everything before re-announcing. Cancelling the release is not merely an
        // optimisation: releasing then loading would destroy and re-create every entity in the column and hand
        // every client a new set of ids for the same trees.
        if (!pendingRelease.remove(column)) pendingLoad.add(column)
      }
    }

    fun release(column: Long) {
      val count = (holders[column] ?: 0) - 1

      if (count <= 0) {
        holders.remove(column)
        val wasOnlyQueued = pendingLoad.remove(column) || asked.remove(column) || answered.remove(column) != null
        if (!wasOnlyQueued) pendingRelease.add(column)
      } else {
        holders[column] = count
      }
    }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    val EMPTY = LongArray(0)

    /** Of a 50 ms tick. The components of what it spawned are attached after the drain and cost about as much again. */
    const val SPARE_NANOS = 2_000_000L

    fun pack(x: Int, y: Int): Long = (x.toLong() shl 32) or (y.toLong() and 0xFFFFFFFFL)
    fun unpackX(packed: Long): Int = (packed shr 32).toInt()
    fun unpackY(packed: Long): Int = packed.toInt()
  }
}
