package net.bestia.zone.world.stream

import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.aoi.EntityVisibility
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Which dynamic entities stand in which chunk, so "who can see this entity" is answered from the subscription
 * a client already holds for that chunk's terrain rather than from a second range query.
 *
 * Thin for the reason [ChunkGroundHeight] is thin: the question belongs to `ecs/`, the chunk arithmetic here.
 * Chunks are stored **normalised**, because that is how [ChunkSubscriptionService] keys the subscription - on
 * a wrapping world an un-normalised key matches no holder.
 *
 * Tick thread only, like the rest of the streaming layer - except [reannounce] and [introduce], which only enqueue.
 */
@Component
class ChunkEntityVisibility(
  private val chunkService: ChunkService,
  private val subscriptions: ChunkSubscriptionService
) : EntityVisibility {

  init {
    // The entities in a chunk become visible with the ground under them and stop being visible with it.
    // Enqueue and return: these fire from inside ChunkStreamSystem's own update.
    subscriptions.onChunkSent { accountId, chunk -> residentsOf(chunk).forEach { appear(accountId, it) } }
    subscriptions.onChunkUnsent { accountId, chunk -> residentsOf(chunk).forEach { vanish(accountId, it) } }
  }

  /**
   * Two halves of one index, in one class because they have to agree: [residents] answers "who is standing
   * here" for an arriving subscriber, [chunkOfEntity] "where was it" for a moving entity.
   */
  private val residents = HashMap<ChunkPos, MutableSet<EntityId>>()
  private val chunkOfEntity = HashMap<EntityId, ChunkPos>()

  /**
   * What each account is owed until `ZoneEngine` drains it. Two sets per account rather than a list of events,
   * so an entity that arrives and leaves inside one tick resolves to one answer - see [appear] and [vanish].
   */
  private val pendingAppear = HashMap<AccountId, MutableSet<EntityId>>()
  private val pendingVanish = HashMap<AccountId, MutableSet<EntityId>>()

  /**
   * Accounts owed a fresh look at everything they hold. A concurrent queue rather than a third
   * [pendingAppear]-shaped map, because this is the only thing here written from off the tick thread - see
   * [EntityVisibility.reannounce].
   */
  private val pendingReannounce = ConcurrentLinkedQueue<AccountId>()

  /** Hidden entities, each with the accounts that still see it. See [EntityVisibility.conceal]. */
  private val concealed = HashMap<EntityId, Set<AccountId>>()
  private val pendingIntroductions = ConcurrentLinkedQueue<Pair<AccountId, List<EntityId>>>()

  override fun moved(entityId: EntityId, position: Vec3L) {
    val move = reindex(entityId, position) ?: return

    // Only the accounts whose answer changed. Crossing between two chunks the same account holds - most
    // crossings, the view being eleven chunks across - is nobody's news.
    val before = seenAcrossBorder.remove(entityId) ?: move.from?.let { subscriptions.subscribersOf(it) } ?: emptySet()
    if (subscriptions.isForeign(move.to)) {
      // Nobody here holds that chunk, and nobody is told the entity left: see [seenAcrossBorder].
      if (before.isNotEmpty()) seenAcrossBorder[entityId] = before
      return
    }
    val after = subscriptions.subscribersOf(move.to)

    after.filterNot { it in before }.forEach { appear(it, entityId) }
    before.filterNot { it in after }.forEach { vanish(it, entityId) }
  }

  /**
   * Entities of this node that stand on another node's ground, each with the accounts that saw it step there.
   * These keep seeing it until that node has taken it over and shows it itself, so no client sees it vanish at
   * the border.
   */
  private val seenAcrossBorder = HashMap<EntityId, Set<AccountId>>()

  /** The accounts that still see [entityId] from this node although it stands on another node's ground. */
  fun seenAcrossBorder(entityId: EntityId): Set<AccountId> {
    return seenAcrossBorder[entityId] ?: emptySet()
  }

  override fun forgot(entityId: EntityId) {
    concealed.remove(entityId)
    seenAcrossBorder.remove(entityId)
    val from = chunkOfEntity.remove(entityId) ?: return
    detach(entityId, from)

    // A destroy broadcasts its own vanish, so nothing is queued here - but anything already queued about
    // this entity has to go, or a snapshot gets built for an entity that no longer exists.
    pendingAppear.forget(entityId)
    pendingVanish.forget(entityId)
  }

  override fun observersOf(entityId: EntityId): Set<AccountId> {
    val chunk = chunkOfEntity[entityId] ?: return emptySet()
    val seeing = seenAcrossBorder[entityId] ?: subscriptions.subscribersOf(chunk)
    val allowed = concealed[entityId] ?: return seeing

    return seeing.filterTo(HashSet()) { it in allowed }
  }

  override fun conceal(entityId: EntityId, keepVisibleTo: Set<AccountId>) {
    concealed[entityId] = keepVisibleTo
    holdersOf(entityId).filter { it !in keepVisibleTo }.forEach { vanish(it, entityId) }
  }

  override fun reveal(entityId: EntityId) {
    val allowed = concealed.remove(entityId) ?: return
    holdersOf(entityId).filter { it !in allowed }.forEach { appear(it, entityId) }
  }

  override fun seeConcealed(entityId: EntityId, accountId: AccountId) {
    val allowed = concealed[entityId] ?: return
    if (accountId in allowed) return

    concealed[entityId] = allowed + accountId
    if (accountId in holdersOf(entityId)) appear(accountId, entityId)
  }

  override fun stopSeeingConcealed(entityId: EntityId, accountId: AccountId) {
    val allowed = concealed[entityId] ?: return
    if (accountId !in allowed) return

    concealed[entityId] = allowed - accountId
    if (accountId in holdersOf(entityId)) vanish(accountId, entityId)
  }

  private fun holdersOf(entityId: EntityId): Set<AccountId> {
    return seenAcrossBorder[entityId] ?: chunkOfEntity[entityId]?.let { subscriptions.subscribersOf(it) } ?: emptySet()
  }

  override fun reannounce(accountId: AccountId) {
    pendingReannounce.add(accountId)
  }

  override fun introduce(accountId: AccountId, entityIds: Collection<EntityId>) {
    pendingIntroductions.add(accountId to entityIds.toList())
  }

  override fun drain(): List<EntityVisibility.Delivery> {
    takeReannouncements()
    takeIntroductions()

    if (pendingAppear.isEmpty() && pendingVanish.isEmpty()) return emptyList()

    val deliveries = (pendingAppear.keys + pendingVanish.keys).mapNotNull { accountId ->
      val appeared = pendingAppear[accountId]?.toList() ?: emptyList()
      val vanished = pendingVanish[accountId]?.toList() ?: emptyList()

      if (appeared.isEmpty() && vanished.isEmpty()) null
      else EntityVisibility.Delivery(accountId, appeared, vanished)
    }

    pendingAppear.clear()
    pendingVanish.clear()

    return deliveries
  }

  /**
   * Folds the requests made since the last tick into this one's arrivals: everything standing in a chunk the
   * account still holds counts as appearing again.
   *
   * Nothing queued to vanish can be resurrected by this. An account stops seeing an entity either because the
   * entity left for a chunk it does not hold, which takes it out of [residents] for every chunk it does, or
   * because the chunk itself was unsent, which takes it out of [ChunkSubscriptionService.sentTo] - so neither
   * survives the scan below.
   */
  private fun takeReannouncements() {
    while (true) {
      val accountId = pendingReannounce.poll() ?: break

      subscriptions.sentTo(accountId).forEach { chunk ->
        residents[chunk]?.forEach { entityId -> appear(accountId, entityId) }
      }
    }
  }

  /** Only entities still indexed: one destroyed since the request has nothing left to snapshot. */
  private fun takeIntroductions() {
    while (true) {
      val (accountId, entityIds) = pendingIntroductions.poll() ?: break

      entityIds.filter { it in chunkOfEntity }.forEach { appear(accountId, it) }
    }
  }

  private fun appear(accountId: AccountId, entityId: EntityId) {
    // A hidden entity arrives for nobody, so walking into view or a fresh subscription cannot betray it.
    if (concealed[entityId]?.contains(accountId) == false) return

    pendingVanish[accountId]?.remove(entityId)
    pendingAppear.getOrPut(accountId) { LinkedHashSet() }.add(entityId)
  }

  private fun vanish(accountId: AccountId, entityId: EntityId) {
    pendingAppear[accountId]?.remove(entityId)
    pendingVanish.getOrPut(accountId) { LinkedHashSet() }.add(entityId)
  }

  /** The chunk [position] falls in, normalised. */
  fun chunkAt(position: Vec3L): ChunkPos =
    chunkService.normalise(ChunkCoords.chunkOf(chunkService.config, position))

  /** The dynamic entities standing in [chunk]; a copy, so a caller may hand it off the tick thread. */
  fun residentsOf(chunk: ChunkPos): List<EntityId> = residents[chunk]?.toList() ?: emptyList()

  /** Where the index believes [entityId] stands, or null if it holds no entry for it. */
  fun chunkHolding(entityId: EntityId): ChunkPos? = chunkOfEntity[entityId]

  /**
   * @return the move it just recorded, or null when the entity stayed in the chunk it was already in - which
   *   is the common case, since crossing a chunk edge takes `chunkSize` tiles of walking.
   */
  fun reindex(entityId: EntityId, position: Vec3L): Transition? {
    // Checked before building a chunk position, because staying put is what nearly every step does.
    val held = chunkOfEntity[entityId]
    if (held != null && ChunkCoords.isInChunk(chunkService.config, position, held)) return null

    val to = chunkAt(position)
    val from = chunkOfEntity.put(entityId, to)

    if (from == to) return null

    from?.let { detach(entityId, it) }
    residents.getOrPut(to) { HashSet() }.add(entityId)

    return Transition(from, to)
  }

  /** Drops [entityId] from every account's queue, and any account left with nothing queued. */
  private fun HashMap<AccountId, MutableSet<EntityId>>.forget(entityId: EntityId) {
    values.forEach { it.remove(entityId) }
    values.removeIf { it.isEmpty() }
  }

  private fun detach(entityId: EntityId, chunk: ChunkPos) {
    val remaining = residents[chunk] ?: return
    remaining.remove(entityId)
    if (remaining.isEmpty()) residents.remove(chunk)
  }

  /** [from] is null when the index had no entry yet, which is how a spawn reads. */
  data class Transition(val from: ChunkPos?, val to: ChunkPos)
}
