package net.bestia.zone.guild

import net.bestia.zone.cluster.presence.DistantMasters
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.guild.persistence.Guild
import net.bestia.zone.guild.persistence.GuildMember
import net.bestia.zone.guild.persistence.GuildMemberRef
import net.bestia.zone.guild.persistence.GuildEmblem
import net.bestia.zone.guild.persistence.GuildEmblemRepository
import net.bestia.zone.guild.persistence.GuildExpulsion
import net.bestia.zone.guild.persistence.GuildExpulsionRepository
import net.bestia.zone.guild.persistence.GuildLogKind
import net.bestia.zone.guild.persistence.GuildMemberRepository
import net.bestia.zone.guild.persistence.GuildRank
import net.bestia.zone.guild.persistence.GuildRepository
import net.bestia.zone.guild.skill.GuildSkillCooldowns
import net.bestia.zone.guild.skill.GuildSkillTree
import net.bestia.zone.identity.ecs.GuildMembership
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.NoActiveSessionException
import net.bestia.zone.skill.SkillId
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.DisplayName
import net.bestia.zone.util.EntityId
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

/**
 * Founding, joining, leaving and running a guild.
 *
 * Every change takes the guild's row lock first, so the rank checks below see the guild as it is, not as an
 * officer's window last saw it. What the live world mirrors - the [GuildMembership] on a member's master,
 * the seal leaving the bag - is applied once the change has committed.
 *
 * Tells nobody: the handlers hand what changed to [GuildInfoPublisher].
 */
@Service
class GuildService(
  private val guildRepository: GuildRepository,
  private val memberRepository: GuildMemberRepository,
  private val masterRepository: MasterRepository,
  private val itemRepository: ItemRepository,
  private val inventoryService: InventoryService,
  private val sessions: ConnectionInfoService,
  private val world: WorldView,
  private val config: GuildConfig,
  private val levels: GuildLevels,
  private val invitations: GuildInvitations,
  private val ledger: GuildExpLedger,
  private val skillTree: GuildSkillTree,
  private val memberships: GuildMemberships,
  private val cooldowns: GuildSkillCooldowns,
  private val log: GuildLog,
  private val emblemRepository: GuildEmblemRepository,
  private val expulsionRepository: GuildExpulsionRepository,
  private val events: ApplicationEventPublisher,
  /** Null on a node that is alone. */
  private val distantMasters: DistantMasters? = null,
  private val gameLog: GameLog = GameLog.SILENT,
) {

  data class SentInvitation(val invitedAccountId: AccountId, val invitation: GuildInvitationSMSG)

  data class Declined(val inviterAccountId: AccountId, val invitedMasterName: String)

  /** [member] is out of [guildId], which goes on. */
  data class Departed(val guildId: Long, val member: GuildMemberRef)

  data class Disbanded(
    val guildId: Long,
    val guildName: String,
    val members: List<GuildMemberRef>,
    val leaderMasterId: Long,
  )

  /**
   * The master [accountId] plays founds a guild named [rawName], spending one Founder's Seal from its bag, and
   * leads it. A taken name rolls the whole transaction back, so the seal is kept. @return the new guild
   */
  @Transactional
  fun found(accountId: AccountId, rawName: String): Long {
    val masterId = playedMasterId(accountId)
    val name = DisplayName.normalizeOrNull(rawName, config.nameMaxLength) ?: throw GuildInvalidNameException()

    if (memberRepository.findGuildIdOfMaster(masterId) != null) {
      throw GuildRequestRefused("master $masterId is already in a guild")
    }

    val sealId = itemRepository.findByIdentifier(FOUNDERS_SEAL)?.id
      ?: throw GuildRequestRefused("items.yml has no $FOUNDERS_SEAL")

    // Locks the master's row; all or nothing, and part of this transaction, so a refusal below keeps the seal.
    if (!inventoryService.consumeAll(masterId, listOf(sealId to 1))) {
      throw GuildRequestRefused("master $masterId holds no $FOUNDERS_SEAL")
    }

    val master = masterRepository.findByIdOrNull(masterId)
      ?: throw GuildRequestRefused("master $masterId is gone")

    // Flushed here so a taken name fails inside the transaction, as the exception below, rather than at commit.
    val guild = try {
      guildRepository.saveAndFlush(Guild(name = name, leader = master))
    } catch (_: DataIntegrityViolationException) {
      throw GuildNameTakenException(name)
    }

    val founded = GameEvent(GameEventKind.GUILD_FOUNDED, masterId, subject = "${guild.id}", detail = name)
    afterCommit { gameLog.record(founded) }

    val leaderRank = GuildRank(
      guild = guild,
      position = GuildRank.LEADER_POSITION,
      name = LEADER_RANK_NAME,
      taxPercent = config.defaultTaxPercent,
      canInvite = true,
      canKick = true,
      canManageRanks = true,
      canUseGuildSkills = true,
      canEditMotd = true,
      canDeposit = true,
      canTake = true,
    )
    guild.ranks.add(leaderRank)
    guild.ranks.add(GuildRank(guild = guild, position = 1, name = MEMBER_RANK_NAME, taxPercent = config.defaultTaxPercent))
    // Ranks first: the leader's member row points at one. A flush, not another save: saving a guild that
    // already has an id merges it, which would persist copies of the ranks and leave these instances transient.
    guildRepository.flush()

    val leader = GuildMember(guild = guild, master = master, rank = leaderRank)
    guild.members.add(leader)
    log.record(guild, GuildLogKind.FOUNDED, master.name)

    val membership = memberships.of(leader)
    afterCommit {
      // The founder acts on this node, so its live bag is here.
      onMasterPlayedHere(GuildMemberRef(accountId, masterId)) { id ->
        get(id, Inventory::class)?.mirrorRemoval(sealId, 1, 0L)
        add(id, membership)
      }
    }

    LOG.info { "Master $masterId founded guild ${guild.id} '$name'" }

    return guild.id
  }

  /** A member whose rank may invite asks the master named [targetName], which must be played and in no guild. */
  @Transactional(readOnly = true)
  fun invite(accountId: AccountId, targetName: String): SentInvitation {
    val masterId = playedMasterId(accountId)
    val guildId = memberRepository.findGuildIdOfMaster(masterId) ?: throw NotInGuildException()
    val guild = guildRepository.findByIdOrNull(guildId) ?: throw NotInGuildException()
    val actor = guild.memberOf(masterId) ?: throw NotInGuildException()

    if (!GuildRankRules.mayInvite(actor)) {
      throw GuildRequestRefused("master $masterId may not invite into guild $guildId")
    }

    val name = targetName.trim()
    val target = masterRepository.findByName(name)
      ?.takeIf { sessions.isPlayingAnywhere(it.account.id, it.id) }
      ?: throw GuildTargetUnavailableException(name)

    // Covers inviting oneself too.
    if (memberRepository.findGuildIdOfMaster(target.id) != null) {
      throw GuildTargetInGuildException(target.name)
    }

    if (expulsionRepository.find(guild.id, target.id) != null) {
      throw GuildTargetExpelledException(target.name)
    }

    val open = invitations.open(
      guildId = guild.id,
      guildName = guild.name,
      seatsFree = levels.maxMembers(guild.extensionLevel) - guild.members.size,
      inviterAccountId = accountId,
      inviterName = actor.master.name,
      invitedAccountId = target.account.id,
      invitedMasterId = target.id,
      invitedMasterName = target.name,
    )

    return SentInvitation(target.account.id, open.toMessage())
  }

  /** The invited player joins, on the guild's lowest rank. @return the guild joined */
  @Transactional
  fun accept(accountId: AccountId, invitationId: Long): Long {
    val open = invitations.take(accountId, invitationId)

    // The invitation was for the master the account played then; switching to another one ends it.
    if (!sessions.isPlaying(accountId, open.invitedMasterId)) {
      throw GuildInvitationExpiredException()
    }

    val guild = guildRepository.findByIdForUpdate(open.guildId) ?: throw GuildInvitationExpiredException()

    if (guild.members.size >= levels.maxMembers(guild.extensionLevel)) {
      throw GuildFullException()
    }

    if (memberRepository.findGuildIdOfMaster(open.invitedMasterId) != null) {
      throw GuildRequestRefused("master ${open.invitedMasterId} joined another guild meanwhile")
    }

    // Expelled after the invitation went out: to the invited player, it simply lapsed.
    if (expulsionRepository.find(guild.id, open.invitedMasterId) != null) {
      throw GuildInvitationExpiredException()
    }

    val master = masterRepository.findByIdOrNull(open.invitedMasterId) ?: throw GuildInvitationExpiredException()
    val rank = guild.lowestRank
    val member = GuildMember(guild = guild, master = master, rank = rank)
    guild.members.add(member)
    log.record(guild, GuildLogKind.JOINED, master.name)

    // Everyone's roster gains the newcomer, so they hear each other's beacons.
    guild.members.forEach { refreshMembership(it) }

    return guild.id
  }

  fun decline(accountId: AccountId, invitationId: Long): Declined {
    val open = invitations.take(accountId, invitationId)

    return Declined(open.inviterAccountId, open.invitedMasterName)
  }

  /** A member leaves. The leader cannot, or the guild would be left without one: it hands the guild over first. */
  @Transactional
  fun leave(accountId: AccountId): Departed {
    val (guild, actor) = lockedGuildOf(playedMasterId(accountId))

    if (actor.isLeader) {
      throw GuildRequestRefused("the leader of guild ${guild.id} cannot leave it")
    }

    log.record(guild, GuildLogKind.LEFT, actor.master.name)

    return remove(guild, actor)
  }

  /** Removes a member of a lower rank and expels it, giving [rawReason]. */
  @Transactional
  fun kick(accountId: AccountId, targetMasterId: Long, rawReason: String): Departed {
    val (guild, actor) = lockedGuildOf(playedMasterId(accountId))
    val target = guild.memberOf(targetMasterId)
      ?: throw GuildRequestRefused("master $targetMasterId is not in guild ${guild.id}")
    val reason = GuildMotdText.cleanOrNull(rawReason, config.expulsionReasonMaxLength, allowLineBreaks = false)
      ?: throw GuildRequestRefused("the reason to kick master $targetMasterId is too long")

    if (!GuildRankRules.mayKick(actor, target)) {
      throw GuildRequestRefused("master ${actor.master.id} may not kick master $targetMasterId")
    }

    expel(guild, target, reason)
    log.record(guild, GuildLogKind.KICKED, actor.master.name, target.master.name, reason)

    return remove(guild, target)
  }

  private fun expel(guild: Guild, target: GuildMember, reason: String) {
    val existing = expulsionRepository.find(guild.id, target.master.id)
    if (existing != null) {
      existing.reason = reason
      existing.at = Instant.now()
      return
    }

    expulsionRepository.save(GuildExpulsion(guild, target.master.id, target.master.name, reason))
    expulsionRepository.findNewest(guild.id).drop(MAX_EXPULSIONS).forEach { expulsionRepository.delete(it) }
  }

  /** Lets the expelled master [masterId] be invited again. @return the guild changed */
  @Transactional
  fun liftExpulsion(accountId: AccountId, masterId: Long): Long {
    val (guild, actor) = lockedGuildOf(playedMasterId(accountId))
    val expulsion = expulsionRepository.find(guild.id, masterId)
      ?: throw GuildRequestRefused("master $masterId is not expelled from guild ${guild.id}")

    if (!GuildRankRules.mayLiftExpulsion(actor)) {
      throw GuildRequestRefused("master ${actor.master.id} may not lift expulsions in guild ${guild.id}")
    }

    expulsionRepository.delete(expulsion)
    log.record(guild, GuildLogKind.EXPULSION_LIFTED, actor.master.name, expulsion.masterName)

    return guild.id
  }

  private fun remove(guild: Guild, member: GuildMember): Departed {
    val ref = refOf(member)
    guild.members.remove(member)
    clearMembership(ref)
    guild.members.forEach { refreshMembership(it) }

    return Departed(guild.id, ref)
  }

  /**
   * The leader hands the guild to the member playing [targetMasterId], who takes the leader's rank; the old
   * leader takes the rank the new one had. @return the guild changed
   */
  @Transactional
  fun transferLeadership(accountId: AccountId, targetMasterId: Long): Long {
    val (guild, actor) = lockedGuildOf(playedMasterId(accountId))
    val target = guild.memberOf(targetMasterId)
      ?: throw GuildRequestRefused("master $targetMasterId is not in guild ${guild.id}")

    if (!GuildRankRules.mayTransferLeadership(actor, target)) {
      throw GuildRequestRefused("master ${actor.master.id} may not hand guild ${guild.id} to master $targetMasterId")
    }

    val leaderRank = actor.rank
    actor.rank = target.rank
    target.rank = leaderRank
    guild.leader = target.master

    refreshMembership(actor)
    refreshMembership(target)
    log.record(guild, GuildLogKind.LEADER_TRANSFERRED, actor.master.name, target.master.name)
    LOG.info { "Guild ${guild.id} handed from master ${actor.master.id} to master $targetMasterId" }

    return guild.id
  }

  /** @return the guild changed */
  @Transactional
  fun setRank(accountId: AccountId, targetMasterId: Long, rankId: Long): Long {
    val (guild, actor) = lockedGuildOf(playedMasterId(accountId))
    val target = guild.memberOf(targetMasterId)
      ?: throw GuildRequestRefused("master $targetMasterId is not in guild ${guild.id}")
    val rank = guild.rank(rankId) ?: throw GuildRequestRefused("guild ${guild.id} has no rank $rankId")

    if (!GuildRankRules.maySetRank(actor, target, rank)) {
      throw GuildRequestRefused("master ${actor.master.id} may not put master $targetMasterId on rank $rankId")
    }

    target.rank = rank
    refreshMembership(target)
    log.record(guild, GuildLogKind.RANK_SET, actor.master.name, target.master.name, rank.name)

    return guild.id
  }

  /**
   * Edits a rank, or adds one at the bottom when [rankId] is 0. The leader's rank keeps every permission,
   * whatever is sent. @return the guild changed
   */
  @Transactional
  fun saveRank(
    accountId: AccountId,
    rankId: Long,
    rawName: String,
    taxPercent: Int,
    canInvite: Boolean,
    canKick: Boolean,
    canManageRanks: Boolean,
    canUseGuildSkills: Boolean,
    canEditMotd: Boolean,
    canDeposit: Boolean,
    canTake: Boolean,
  ): Long {
    val (guild, actor) = lockedGuildOf(playedMasterId(accountId))
    val name = DisplayName.normalizeOrNull(rawName, config.rankNameMaxLength) ?: throw GuildInvalidNameException()

    if (taxPercent !in config.minTaxPercent..config.maxTaxPercent) {
      throw GuildRequestRefused("tax $taxPercent is outside ${config.minTaxPercent}..${config.maxTaxPercent}")
    }

    if (rankId == NEW_RANK) {
      if (!GuildRankRules.mayManageRanks(actor) || guild.ranks.size >= config.maxRanks) {
        throw GuildRequestRefused("master ${actor.master.id} may not add a rank to guild ${guild.id}")
      }

      val position = guild.ranks.maxOf { it.position } + 1
      val rank = GuildRank(
        guild, position, name, taxPercent, canInvite, canKick, canManageRanks, canUseGuildSkills, canEditMotd,
        canDeposit, canTake
      )
      if (!GuildRankRules.mayGrant(actor, rank)) {
        throw GuildRequestRefused("master ${actor.master.id} may not grant all permissions of the new rank")
      }
      guild.ranks.add(rank)
      log.record(guild, GuildLogKind.RANK_ADDED, actor.master.name, detail = name)

      return guild.id
    }

    val rank = guild.rank(rankId) ?: throw GuildRequestRefused("guild ${guild.id} has no rank $rankId")
    if (!GuildRankRules.mayEditRank(actor, rank)) {
      throw GuildRequestRefused("master ${actor.master.id} may not edit rank $rankId")
    }
    val wanted = GuildRank(
      guild, rank.position, name, taxPercent, canInvite, canKick, canManageRanks, canUseGuildSkills, canEditMotd,
      canDeposit, canTake
    )
    if (!rank.isLeaderRank && !GuildRankRules.mayGrant(actor, wanted, before = rank)) {
      throw GuildRequestRefused("master ${actor.master.id} may not grant all permissions sent for rank $rankId")
    }

    rank.name = name
    rank.taxPercent = taxPercent
    if (!rank.isLeaderRank) {
      rank.canInvite = canInvite
      rank.canKick = canKick
      rank.canManageRanks = canManageRanks
      rank.canUseGuildSkills = canUseGuildSkills
      rank.canEditMotd = canEditMotd
      rank.canDeposit = canDeposit
      rank.canTake = canTake
    }

    guild.members.filter { it.rank.id == rank.id }.forEach { refreshMembership(it) }
    log.record(guild, GuildLogKind.RANK_EDITED, actor.master.name, detail = name)

    return guild.id
  }

  /** Removes an empty rank. The leader's rank stays, and so does the last rank below it. @return the guild */
  @Transactional
  fun deleteRank(accountId: AccountId, rankId: Long): Long {
    val (guild, actor) = lockedGuildOf(playedMasterId(accountId))
    val rank = guild.rank(rankId) ?: throw GuildRequestRefused("guild ${guild.id} has no rank $rankId")

    val allowed = !rank.isLeaderRank &&
      GuildRankRules.mayEditRank(actor, rank) &&
      guild.members.none { it.rank.id == rank.id } &&
      guild.ranks.count { !it.isLeaderRank } > 1

    if (!allowed) {
      throw GuildRequestRefused("master ${actor.master.id} may not delete rank $rankId")
    }

    guild.ranks.remove(rank)
    log.record(guild, GuildLogKind.RANK_DELETED, actor.master.name, detail = rank.name)

    return guild.id
  }

  /** Replaces the guild's message of the day; blank clears it. The window limits the lengths, so a longer one is refused. */
  @Transactional
  fun setMotd(accountId: AccountId, rawTitle: String, rawBody: String): Long {
    val (guild, actor) = lockedGuildOf(playedMasterId(accountId))

    if (!GuildRankRules.mayEditMotd(actor)) {
      throw GuildRequestRefused("master ${actor.master.id} may not edit the message of the day of guild ${guild.id}")
    }

    val title = GuildMotdText.cleanOrNull(rawTitle, config.motdTitleMaxLength, allowLineBreaks = false)
    val body = GuildMotdText.cleanOrNull(rawBody, config.motdBodyMaxLength, allowLineBreaks = true)
    if (title == null || body == null) {
      throw GuildRequestRefused("the message of the day for guild ${guild.id} is too long")
    }

    guild.motdTitle = title
    guild.motdBody = body
    log.record(guild, GuildLogKind.MOTD_CHANGED, actor.master.name)

    return guild.id
  }

  /**
   * The leader of a guild that learned Guild Emblem replaces its emblem with [upload]. The window only offers a
   * 32x32 PNG it made itself, so anything else is refused. @return the guild
   */
  @Transactional
  fun setEmblem(accountId: AccountId, upload: ByteArray): Long {
    val emblem = EmblemImage.cleanOrNull(upload)
      ?: throw GuildRequestRefused("account $accountId sent no valid emblem")
    val (guild, actor) = lockedGuildOf(playedMasterId(accountId))

    if (!actor.isLeader || guild.skillLevel(SkillId.GUILD_EMBLEM.name) < 1) {
      throw GuildRequestRefused("master ${actor.master.id} may not set the emblem of guild ${guild.id}")
    }

    bearEmblem(guild, emblem)
    log.record(guild, GuildLogKind.EMBLEM_CHANGED, actor.master.name)

    return guild.id
  }

  /**
   * Makes the guild the heir of a ruling house of the history: it carries the house's name, and the house's arms
   * become its emblem.
   */
  @Transactional
  fun becomeHeirOf(guildId: Long, dynasty: Int, houseName: String, nameSeed: Long) {
    val guild = guildRepository.findByIdForUpdate(guildId) ?: throw NotInGuildException()

    guild.houseDynasty = dynasty
    guild.houseName = houseName
    val claimed = GameEvent(GameEventKind.HOUSE_CLAIMED, guild.leader.id, subject = "$dynasty", detail = houseName)
    afterCommit { gameLog.record(claimed) }
    bearEmblem(guild, HouseSigils.of(nameSeed))
  }

  private fun bearEmblem(guild: Guild, emblem: EmblemImage.Clean) {
    val stored = emblemRepository.findByIdOrNull(guild.id)
    if (stored == null) {
      emblemRepository.save(GuildEmblem(guild.id, emblem.hash, emblem.png))
    } else {
      stored.hash = emblem.hash
      stored.png = emblem.png
    }
    guild.emblemHash = emblem.hash
    guild.members.forEach { refreshMembership(it) }
  }

  /** The leader spends a skill point on the guild skill [skillId]. @return the guild */
  @Transactional
  fun investSkill(accountId: AccountId, skillId: Long): Long {
    val (guild, actor) = lockedGuildOf(playedMasterId(accountId))
    val node = skillTree.find(skillId) ?: throw GuildRequestRefused("skill $skillId is no guild skill")

    // The window offers only what these allow, so a refusal is a stale window or no client of ours.
    val allowed = actor.isLeader &&
      levels.skillPoints(guild.level, guild.spentSkillPoints) > 0 &&
      skillTree.mayRaise(node, guild::skillLevel)

    if (!allowed) {
      throw GuildRequestRefused("master ${actor.master.id} may not raise ${node.identifier} of guild ${guild.id}")
    }

    guild.skillLevels[node.identifier] = guild.skillLevel(node.identifier) + 1
    guild.members.forEach { refreshMembership(it) }
    log.record(guild, GuildLogKind.SKILL_LEARNED, actor.master.name, detail = node.skillId.toString())

    val guildId = guild.id
    when (node.identifier) {
      SkillId.OFFICIAL_GUILD_APPROVAL.name -> afterCommit { events.publishEvent(GuildApprovedEvent(this, guildId)) }
      SkillId.STRENGTHEN_WATCHERS.name -> {
        val level = guild.skillLevel(node.identifier)
        afterCommit { events.publishEvent(GuildWatchersStrengthenedEvent(this, guildId, level)) }
      }
    }

    return guild.id
  }

  /** The leader ends the guild for everyone, confirmed by typing its name. The seal is not given back. */
  @Transactional
  fun disband(accountId: AccountId, confirmName: String): Disbanded {
    val (guild, actor) = lockedGuildOf(playedMasterId(accountId))

    if (!actor.isLeader || confirmName.trim() != guild.name) {
      throw GuildRequestRefused("master ${actor.master.id} may not disband guild ${guild.id}")
    }

    val guildId = guild.id
    val guildName = guild.name
    val members = guild.members.map { refOf(it) }

    // Members before ranks, since every member row points at a rank; left to the cascade, the order is not ours.
    guild.members.clear()
    guildRepository.flush()
    log.forget(guildId)
    emblemRepository.deleteById(guildId)
    expulsionRepository.deleteByGuildId(guildId)
    guildRepository.delete(guild)

    members.forEach { clearMembership(it) }
    afterCommit {
      ledger.discard(guildId)
      invitations.dropFor(guildId)
      cooldowns.forget(guildId)
    }

    LOG.info { "Guild $guildId disbanded by its leader" }

    return Disbanded(guildId, guildName, members, leaderMasterId = actor.master.id)
  }

  /** The name of the guild [masterId] leads, or null. */
  @Transactional(readOnly = true)
  fun guildNameLedBy(masterId: Long): String? {
    return guildRepository.findNameLedBy(masterId)
  }

  /** What happened to one of the guild's Strongholds; [strongholdName] is the detail. */
  @Transactional
  fun logStronghold(guildId: Long, kind: GuildLogKind, actorName: String, strongholdName: String) {
    val guild = guildRepository.findByIdForUpdate(guildId) ?: throw NotInGuildException()

    log.record(guild, kind, actorName, detail = strongholdName)
  }

  /** Every take from the guild storage goes into the guild log, with the amount as the target and the item as detail. */
  @Transactional
  fun logStorageTake(masterId: Long, itemId: Long, amount: Int) {
    val (guild, member) = lockedGuildOf(masterId)

    log.record(guild, GuildLogKind.STORAGE_TAKEN, member.master.name, amount.toString(), itemId.toString())
  }

  /**
   * Takes a master out of its guild right before the master row is deleted. A leader is never deleted (see
   * `MasterDeletionService`), so this only ever removes a plain member. @return the guild it left, or null
   */
  @Transactional
  fun detachDeletedMaster(masterId: Long): Long? {
    val guildId = memberRepository.findGuildIdOfMaster(masterId) ?: return null
    val guild = guildRepository.findByIdForUpdate(guildId) ?: return null
    val member = guild.memberOf(masterId)?.takeUnless { it.isLeader } ?: return null

    guild.members.remove(member)
    // Deleted and flushed now: left to orphan removal at the next flush, it would run after the master's own
    // delete and trip over the foreign key.
    memberRepository.delete(member)
    memberRepository.flush()

    return guildId
  }

  private fun playedMasterId(accountId: AccountId): Long {
    return sessions.activeMasterIdOf(accountId)
      ?: throw GuildRequestRefused("account $accountId plays no master")
  }

  private data class Locked(val guild: Guild, val actor: GuildMember)

  private fun lockedGuildOf(masterId: Long): Locked {
    val guildId = memberRepository.findGuildIdOfMaster(masterId) ?: throw NotInGuildException()
    val guild = guildRepository.findByIdForUpdate(guildId) ?: throw NotInGuildException()
    val actor = guild.memberOf(masterId) ?: throw NotInGuildException()

    return Locked(guild, actor)
  }

  private fun refOf(member: GuildMember) = GuildMemberRef(member.master.account.id, member.master.id)

  private fun refreshMembership(member: GuildMember) {
    val ref = refOf(member)
    val membership = memberships.of(member)

    afterCommit {
      onPlayedMaster(ref, membership)
    }
  }

  private fun clearMembership(ref: GuildMemberRef) {
    afterCommit {
      onPlayedMaster(ref, membership = null)
    }
  }

  /**
   * Sets [membership] on the member's master on whichever node plays it; null takes it off. Members not being
   * played get their membership from the database when they next log in.
   */
  private fun onPlayedMaster(ref: GuildMemberRef, membership: GuildMembership?) {
    if (!sessions.isPlaying(ref.accountId, ref.masterId)) {
      if (membership != null) {
        distantMasters?.give(ref.accountId, ref.masterId, membership)
      } else {
        distantMasters?.takeAway(ref.accountId, ref.masterId, GuildMembership::class)
      }
      return
    }

    onMasterPlayedHere(ref) { id -> if (membership != null) add(id, membership) else remove(id, GuildMembership::class) }
  }

  private fun onMasterPlayedHere(ref: GuildMemberRef, block: World.(EntityId) -> Unit) {
    if (!sessions.isPlaying(ref.accountId, ref.masterId)) return

    val entityId = try {
      sessions.getSelectedMasterEntityId(ref.accountId)
    } catch (_: NoActiveSessionException) {
      return
    }

    world.modify(entityId) { id -> block(id) }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    /** The item a guild is founded with, by its `item-db-name`. */
    const val FOUNDERS_SEAL = "founders_seal"

    /** As many as Ragnarok Online's guild window lists; the oldest goes first. */
    const val MAX_EXPULSIONS = 32

    /** [saveRank]'s rank id for "a new one". */
    const val NEW_RANK = 0L

    // Only the founding names; the leader renames them like any other.
    private const val LEADER_RANK_NAME = "Guild Master"
    private const val MEMBER_RANK_NAME = "Member"
  }
}
