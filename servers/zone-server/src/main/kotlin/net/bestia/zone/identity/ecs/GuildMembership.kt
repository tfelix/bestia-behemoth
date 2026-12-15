package net.bestia.zone.identity.ecs

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.util.AccountId

/**
 * Marks a master entity as being in a guild, with what the tick needs to know about it, so guild features work
 * with a plain component read: the name, rank title and emblem its [net.bestia.zone.guild.ecs.GuildTag] shows, the tax
 * its rank pays, whether it leads, may cast guild skills or use the guild storage, the guild's skill levels, and the roster that hears
 * its [net.bestia.zone.guild.ecs.GuildMemberBeacon].
 *
 * Kept up to date by `GuildService` once a change has committed - a member joining or leaving, a new rank, a
 * rank's tax, a skill point spent - and added by `MasterEntitySpawner` when the master logs in.
 */
data class GuildMembership(
  val guildId: Long,
  val taxPercent: Int,
  val guildName: String = "",
  val rankTitle: String = "",
  val emblemHash: String = "",
  /** The ruling house the guild is the heir of; empty for most guilds. */
  val houseName: String = "",
  /** The chronicle's index of that house. */
  val houseDynasty: Int? = null,
  val isLeader: Boolean = false,
  val mayUseGuildSkills: Boolean = false,
  /** Put items into, and take them out of, the guild storage. */
  val mayDeposit: Boolean = false,
  val mayTake: Boolean = false,
  /** By `skills.yml` identifier; a skill the guild never learned has no entry. */
  val skillLevels: Map<String, Int> = emptyMap(),
  val members: Set<Member> = emptySet(),
) : Component {

  /** Keyed by master as well as account, as in [PartyMembership]: an account may play another of its masters. */
  data class Member(
    val accountId: AccountId,
    val masterId: Long,
  )

  fun skillLevel(identifier: String): Int {
    return skillLevels[identifier] ?: 0
  }
}
