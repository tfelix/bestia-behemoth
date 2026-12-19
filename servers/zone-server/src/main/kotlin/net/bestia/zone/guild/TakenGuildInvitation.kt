package net.bestia.zone.guild

import net.bestia.zone.util.AccountId

/** An invitation that was answered and is no longer open. */
data class TakenGuildInvitation(
  val guildId: Long,
  val inviterAccountId: AccountId,
  val invitedMasterId: Long,
  val invitedMasterName: String,
)
