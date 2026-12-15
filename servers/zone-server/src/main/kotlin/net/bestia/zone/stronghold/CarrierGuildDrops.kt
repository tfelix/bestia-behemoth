package net.bestia.zone.stronghold

import net.bestia.zone.ai.domain.bestia.GuildStorageDrops
import net.bestia.zone.ai.domain.bestia.GuildStorageDrops.Standing
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.guild.GuildMemberships
import net.bestia.zone.identity.ecs.GuildAffiliation
import net.bestia.zone.identity.ecs.GuildMembership
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.item.container.ItemHandover
import net.bestia.zone.item.ecs.ExchangeReach
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemOwner
import net.bestia.zone.item.ecs.SlotStorage
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.skill.SkillId
import net.bestia.zone.stronghold.ecs.Steward
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap

/**
 * Lets a carrier put goods into its master's guild storage at a steward, as far as the master's rank allows. A carrier
 * works while its master is offline, when no master entity carries the membership, so that is read from the database
 * now and then and remembered. Tick thread only, but for the lookup's write-back.
 */
@Service
class CarrierGuildDrops(
  private val storages: GuildStorages,
  private val strongholds: StrongholdRegistry,
  private val memberships: GuildMemberships,
  private val handover: ItemHandover,
  private val jobs: AsyncJobExecutor,
  private val now: () -> Long = System::currentTimeMillis,
) : GuildStorageDrops {

  /** A master's membership as last read, null for none, with when it was asked for. */
  private class Looked(val membership: GuildMembership?, val askedAtMs: Long, val known: Boolean)

  private val offline = ConcurrentHashMap<Long, Looked>()

  override val reads: ComponentClassSet =
    setOf(OwnedBestia::class, Steward::class, Position::class, SlotStorage::class) + GuildAffiliation.READS
  override val writes: ComponentClassSet = setOf(Inventory::class)

  override fun standingOf(world: World, bestiaId: EntityId): Standing {
    val looked = membershipOf(world, bestiaId) ?: return Standing.UNKNOWN
    val membership = looked.membership ?: return Standing.REFUSED
    val learned = membership.skillLevel(SkillId.GUILD_STORAGE.name) > 0

    return if (membership.mayDeposit && learned) Standing.ALLOWED else Standing.REFUSED
  }

  override fun stewardNear(world: World, bestiaId: EntityId, near: Vec3L): GuildStorageDrops.Steward? {
    val guildId = membershipOf(world, bestiaId)?.membership?.guildId ?: return null
    var nearest: GuildStorageDrops.Steward? = null
    world.query(Steward::class, Position::class).each { id ->
      if (strongholds.on(get<Steward>().rank)?.guildId != guildId) return@each
      val at = get<Position>().toVec3L()
      if (nearest == null || at.distance(near) < nearest!!.position.distance(near)) nearest = GuildStorageDrops.Steward(id, at)
    }

    return nearest
  }

  override fun whatFits(world: World, bestiaId: EntityId, goods: List<Inventory.Item>): List<Inventory.Item> {
    val membership = membershipOf(world, bestiaId)?.membership ?: return emptyList()

    return SlotStorage.whatFits(storages.contentsOf(membership.guildId), goods, storages.slotsOf(membership))
  }

  override fun handIn(
    world: World,
    bestiaId: EntityId,
    steward: GuildStorageDrops.Steward,
    goods: List<Inventory.Item>,
  ): Map<Long, Int> {
    if (standingOf(world, bestiaId) != Standing.ALLOWED) return emptyMap()
    if (!ExchangeReach.within(world, bestiaId, steward.entityId)) return emptyMap()
    val membership = membershipOf(world, bestiaId)?.membership ?: return emptyMap()
    val masterId = world.get(bestiaId, OwnedBestia::class)?.masterId ?: return emptyMap()
    val giver = ItemOwner.holderOf(world, bestiaId, masterId)?.let { ItemHandover.Party(bestiaId, it) } ?: return emptyMap()
    val receiver = storages.receiverFor(world, membership.guildId, steward.entityId) ?: return emptyMap()

    val handed = HashMap<Long, Int>()
    for (pile in whatFits(world, bestiaId, goods)) {
      // Read before handing: handing a whole pile over empties it.
      val itemId = pile.itemId
      val amount = pile.amount
      if (handover.hand(world, masterId, giver, receiver, pile.playerItemId, amount)) handed.merge(itemId, amount, Int::plus)
    }

    return handed
  }

  /** Live while the master plays; otherwise what the database said last, asked again every few minutes. */
  private fun membershipOf(world: World, bestiaId: EntityId): Looked? {
    GuildAffiliation.membershipOf(world, bestiaId)?.let { return Looked(it, now(), known = true) }
    val masterId = world.get(bestiaId, OwnedBestia::class)?.masterId ?: return null

    val looked = offline[masterId]
    if (looked == null || now() - looked.askedAtMs > REFRESH_MS) {
      // Marked as asked first, so the sweeps until the answer comes do not ask again.
      offline[masterId] = Looked(looked?.membership, now(), looked?.known == true)
      jobs.submit(key = masterId) { offline[masterId] = Looked(memberships.of(masterId), now(), known = true) }
    }

    return looked?.takeIf { it.known }
  }

  private companion object {
    /** A rank changed while the master is away reaches the carrier within this. */
    const val REFRESH_MS = 5 * 60 * 1000L
  }
}
