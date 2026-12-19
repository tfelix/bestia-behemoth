package net.bestia.zone.cluster.presence

import net.bestia.zone.util.AccountId

/** Keeps the open invitations of one kind on the node that made them. An invitation id carries that node. */
interface InvitationDesk {
  val kind: Int

  /** @return the invitation, taken out, or null when it is gone or not for [accountId]. Must not wait. */
  fun takeForOtherNode(accountId: AccountId, invitationId: Long): Any?
}
