package net.bestia.zone.guild

import net.bestia.zone.cluster.presence.InvitationDesk
import net.bestia.zone.util.AccountId
import org.springframework.stereotype.Component

@Component
class GuildInvitationDesk(
  private val invitations: GuildInvitations,
) : InvitationDesk {

  override val kind = KIND

  override fun takeForOtherNode(accountId: AccountId, invitationId: Long): Any? {
    return runCatching { invitations.takeOwn(accountId, invitationId) }.getOrNull()
  }

  companion object {
    const val KIND = 2
  }
}
