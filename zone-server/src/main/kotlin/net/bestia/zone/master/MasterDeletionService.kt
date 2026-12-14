package net.bestia.zone.master

import net.bestia.zone.account.persistence.OrderPlaceRepository
import net.bestia.zone.master.bestia.NamedPlaces
import net.bestia.zone.bestia.persistence.DiaryLineRepository
import net.bestia.zone.crafting.KnownRecipeStore
import net.bestia.zone.fact.FactService
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.battle.persistence.StatusEffectPersistenceService
import net.bestia.zone.compendium.CompendiumStore
import net.bestia.zone.item.container.ItemInstanceDependents
import net.bestia.zone.item.persistence.ItemInstanceRepository
import net.bestia.zone.guild.GuildService
import net.bestia.zone.party.PartyService
import net.bestia.zone.util.AccountId
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.account.persistence.OrderPresetRepository

/**
 * Permanently deletes a master and everything that only existed because of it.
 *
 * The counterpart to [MasterFactory], and like it the database half only - it does not despawn anything,
 * because it refuses to run at all while the master is still in the world (see [Denial.IN_USE]). Deletion
 * is offered on the character selection screen, where by definition no master is selected.
 *
 * ### What goes with the master
 * Owned bestias, both item containers' worth of inventory (the master's and each bestia's), learned skills
 * and the master's persisted status effects. Three of those ride along on JPA cascades declared in
 * [Master]; the rest are cleaned up here because nothing links them to the master by a cascading
 * association:
 *
 * - **Party membership** ([PartyService.detachDeletedMaster]) - `Party.owner` is a non-null FK, so a master
 *   that owns a party cannot simply be deleted underneath it.
 * - **Guild membership** ([GuildService.detachDeletedMaster]) - a member row points at the master. A guild's
 *   leader is not deleted at all ([Denial.LEADS_GUILD]): nobody could take the guild over.
 * - **Held item instances** - the container cascade deletes the *slots* but deliberately not the
 *   [net.bestia.zone.item.persistence.ItemInstance] rows in them (an instance outlives its placement so it
 *   survives being moved). With their owner gone nothing can ever reach them again, so they are deleted
 *   here, after the slots that pointed at them.
 * - **Persisted status effects** - stored against [Master.entityId], which is not a foreign key to anything.
 * - **Compendium entries** ([CompendiumStore.deleteAllOf]) - each row is a foreign key to the master.
 * - **Learned blueprints** ([KnownRecipeStore.deleteAllOf]) - each row is a foreign key to the master.
 * - **Learned facts** ([FactService.deleteAllOf]) - keyed by the master's id, without a foreign key.
 * - **Order presets** ([OrderPresetRepository]), **named places** ([OrderPlaceRepository]) and **diary lines**
 *   ([DiaryLineRepository]) - keyed by the master's id, without a foreign key.
 * - **Rows a higher slice keeps per master** ([MasterDependents]), such as card decks.
 * - **Rows keyed by an item instance** ([ItemInstanceDependents]) - a map chart or a spell scroll's attack is
 *   keyed by a real foreign key to the item instance that carries it, so it has to go before the instance does.
 */
@Service
class MasterDeletionService(
  private val masterRepository: MasterRepository,
  private val partyService: PartyService,
  private val guildService: GuildService,
  private val itemInstanceRepository: ItemInstanceRepository,
  private val instanceDependents: List<ItemInstanceDependents>,
  private val compendiumStore: CompendiumStore,
  private val knownRecipeStore: KnownRecipeStore,
  private val factService: FactService,
  private val orderPresets: OrderPresetRepository,
  private val diaryLines: DiaryLineRepository,
  private val orderPlaces: OrderPlaceRepository,
  private val namedPlaces: NamedPlaces,
  private val masterDependents: List<MasterDependents>,
  private val statusEffectPersistenceService: StatusEffectPersistenceService,
  private val world: WorldView,
) {

  enum class Denial {
    /** The master does not exist, or exists but belongs to a different account - reported as one reason. */
    NOT_OWNED,
    NAME_MISMATCH,
    IN_USE,
    /** The master leads a guild, which has to be disbanded first. Carries the guild's name. */
    LEADS_GUILD
  }

  sealed interface Result {
    /**
     * [partyResult] is what the master's party membership turned into, or null when it had none, and [guildId]
     * the guild it left, if any. The caller owns telling the remaining members - this service does not send
     * messages.
     */
    data class Deleted(
      val masterName: String,
      val partyResult: PartyService.LeavePartyResult?,
      val guildId: Long? = null,
    ) : Result

    /** [args] fill the refusal's wording, see [Denial.LEADS_GUILD]. */
    data class Denied(val reason: Denial, val args: List<String> = emptyList()) : Result
  }

  @Transactional
  fun delete(accountId: AccountId, masterId: Long, confirmationName: String): Result {
    val master = masterRepository.findByIdOrNull(masterId)

    // A master of somebody else's and a master that never existed answer identically, so deleting cannot be
    // used to find out which ids are real.
    if (master == null || master.account.id != accountId) {
      LOG.warn { "Account $accountId tried to delete master $masterId which it does not own" }

      return Result.Denied(Denial.NOT_OWNED)
    }

    // Re-checked here rather than trusted from the client: the typed name is the only thing standing between
    // a misrouted click and a character that cannot be brought back.
    if (master.name != confirmationName.trim()) {
      return Result.Denied(Denial.NAME_MISMATCH)
    }

    if (isStillInTheWorld(master)) {
      LOG.info { "Refusing to delete master $masterId for account $accountId: it is still live in the world" }

      return Result.Denied(Denial.IN_USE)
    }

    guildService.guildNameLedBy(master.id)?.let { guildName ->
      return Result.Denied(Denial.LEADS_GUILD, listOf(guildName))
    }

    // Everything the log line and the reply need is read out now: once the delete below has been flushed,
    // touching the master's lazy associations again is reaching into a row that is gone.
    val masterName = master.name
    val ownedBestias = master.bestias.ownedBestias
    val entityIds = listOf(master.entityId) + ownedBestias.mapNotNull { it.entityId }

    // Read out before the cascade takes the slots away, deleted after it has.
    val heldInstanceIds = (listOf(master.container) + ownedBestias.map { it.container })
      .flatMap { container -> container.slots }
      .mapNotNull { slot -> slot.itemInstance?.id }

    val partyResult = partyService.detachDeletedMaster(master)
    val guildId = guildService.detachDeletedMaster(master.id)

    compendiumStore.deleteAllOf(masterId)
    knownRecipeStore.deleteAllOf(masterId)
    factService.deleteAllOf(masterId)
    orderPresets.deleteAllByMasterId(masterId)
    diaryLines.deleteAllByMasterId(masterId)
    orderPlaces.deleteAllByMasterId(masterId)
    namedPlaces.of(masterId).forEach { namedPlaces.remove(it.id) }
    masterDependents.forEach { it.deleteFor(masterId) }

    // Removed from the account's collection as well as deleted: `Account.master` cascades ALL but has no
    // orphanRemoval, so a still-listed master would be cascade-persisted again on flush - after we deleted it.
    master.account.master.remove(master)
    masterRepository.delete(master)

    // Forces the master and its cascaded container slots out before the instances those slots referenced are
    // deleted, so the delete does not run into the still-present foreign key.
    masterRepository.flush()

    if (heldInstanceIds.isNotEmpty()) {
      // Before the instances: their item_instance_id is a foreign key, so the other order violates it.
      instanceDependents.forEach { it.deleteFor(heldInstanceIds) }
      itemInstanceRepository.deleteAllById(heldInstanceIds)
    }

    statusEffectPersistenceService.deleteFor(entityIds)

    LOG.info {
      "Deleted master $masterId ('$masterName') of account $accountId, " +
          "including ${ownedBestias.size} bestias and ${heldInstanceIds.size} item instances"
    }

    return Result.Deleted(masterName, partyResult, guildId)
  }

  /**
   * Normally false - deletion is offered on the selection screen, before a master is picked. It is true
   * while a master is playing, and briefly after a logout until `PersistAndRemoveSystem` has written it
   * back; deleting in that window would race the persist job into re-inserting rows behind us.
   *
   * The owned bestias are checked as well as the master itself.
   */
  private fun isStillInTheWorld(master: Master): Boolean {
    return world.read {
      isAlive(master.entityId) || OwnedBestia.ownedBy(this, master.id).isNotEmpty()
    }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
