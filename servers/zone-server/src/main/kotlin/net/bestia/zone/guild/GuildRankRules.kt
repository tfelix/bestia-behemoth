package net.bestia.zone.guild

import net.bestia.zone.guild.persistence.GuildMember
import net.bestia.zone.guild.persistence.GuildRank

/**
 * Who in a guild may do what to whom. Pure, so the hierarchy can be tested without a database.
 *
 * The leader may act on everyone but themself. Anybody else acts only on members and ranks *below* their own
 * rank: a rank that may manage ranks could otherwise grant itself whatever it liked, or demote whoever outranks
 * it.
 */
object GuildRankRules {

  fun mayInvite(actor: GuildMember): Boolean = actor.isLeader || actor.rank.canInvite

  fun mayKick(actor: GuildMember, target: GuildMember): Boolean {
    return (actor.isLeader || actor.rank.canKick) && outranks(actor, target)
  }

  /** Moving [target] onto [rank]. Nobody is moved onto the leader's rank, and the leader is never moved. */
  fun maySetRank(actor: GuildMember, target: GuildMember, rank: GuildRank): Boolean {
    if (rank.isLeaderRank || !mayManageRanks(actor) || !outranks(actor, target)) {
      return false
    }

    return actor.isLeader || rank.position > actor.rank.position
  }

  /** Editing [rank]'s name, tax or permissions. The leader's rank is the leader's alone to rename or tax. */
  fun mayEditRank(actor: GuildMember, rank: GuildRank): Boolean {
    if (rank.isLeaderRank) {
      return actor.isLeader
    }

    return mayManageRanks(actor) && (actor.isLeader || rank.position > actor.rank.position)
  }

  fun mayManageRanks(actor: GuildMember): Boolean = actor.isLeader || actor.rank.canManageRanks

  /**
   * Turning [before] into [wanted], or adding [wanted]. Nobody gives a rank a permission they lack, or an officer
   * could put a friend on it who empties the storage for them. What the rank has already may stay.
   */
  fun mayGrant(actor: GuildMember, wanted: GuildRank, before: GuildRank? = null): Boolean {
    return actor.isLeader || PERMISSIONS.all { holds ->
      !holds(wanted) || holds(actor.rank) || (before != null && holds(before))
    }
  }

  /** Letting an expelled master be invited again: whoever may kick, since kicking is what put it there. */
  fun mayLiftExpulsion(actor: GuildMember): Boolean {
    return actor.isLeader || actor.rank.canKick
  }

  fun mayTransferLeadership(actor: GuildMember, target: GuildMember): Boolean {
    return actor.isLeader && actor.master.id != target.master.id
  }

  fun mayEditMotd(member: GuildMember): Boolean {
    return member.isLeader || member.rank.canEditMotd
  }

  fun mayUseGuildSkills(member: GuildMember): Boolean {
    return member.isLeader || member.rank.canUseGuildSkills
  }

  fun mayDeposit(member: GuildMember): Boolean {
    return member.isLeader || member.rank.canDeposit
  }

  fun mayTake(member: GuildMember): Boolean {
    return member.isLeader || member.rank.canTake
  }

  /** The leader outranks everyone else; anyone else only those on a lower rank. Never oneself. */
  fun outranks(actor: GuildMember, target: GuildMember): Boolean {
    if (actor.master.id == target.master.id || target.isLeader) {
      return false
    }

    return actor.isLeader || target.rank.position > actor.rank.position
  }

  private val PERMISSIONS: List<(GuildRank) -> Boolean> = listOf(
    GuildRank::canInvite,
    GuildRank::canKick,
    GuildRank::canManageRanks,
    GuildRank::canUseGuildSkills,
    GuildRank::canEditMotd,
    GuildRank::canDeposit,
    GuildRank::canTake,
  )
}
