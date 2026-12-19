package net.bestia.zone.party

import net.bestia.zone.util.AccountId

/** An invitation that was answered and is no longer open. */
data class TakenPartyInvitation(
  val partyId: Long,
  val inviterAccountId: AccountId,
  val invitedMasterId: Long,
  val invitedMasterName: String,
)
