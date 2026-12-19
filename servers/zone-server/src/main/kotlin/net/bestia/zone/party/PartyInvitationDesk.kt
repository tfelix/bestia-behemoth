package net.bestia.zone.party

import net.bestia.zone.cluster.presence.InvitationDesk
import net.bestia.zone.util.AccountId
import org.springframework.stereotype.Component

@Component
class PartyInvitationDesk(
  private val parties: PartyService,
) : InvitationDesk {

  override val kind = KIND

  override fun takeForOtherNode(accountId: AccountId, invitationId: Long): Any? {
    return parties.takeOpenInvitation(accountId, invitationId)
  }

  companion object {
    const val KIND = 1
  }
}
