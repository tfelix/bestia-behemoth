package net.bestia.zone.session

import net.bestia.account.Authority
import net.bestia.protocol.EnvelopeProto.Envelope
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.message.MessageEnvelopeReceivedEvent
import net.bestia.zone.util.AccountId
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component

/** The game runs in this process: what comes in is published here as events. */
@Component
class LocalClientInbound(
  private val events: ApplicationEventPublisher,
  private val inbox: AccountTaskExecutor,
) : ClientInbound {

  override fun connected(accountId: AccountId, authorities: Set<Authority>) {
    publishInOrder(accountId, AccountConnectedEvent(source = this, accountId = accountId, authorities = authorities))
  }

  override fun received(accountId: AccountId, envelope: Envelope) {
    events.publishEvent(MessageEnvelopeReceivedEvent(this, accountId, envelope))
  }

  override fun disconnected(accountId: AccountId) {
    publishInOrder(accountId, AccountDisconnectedEvent(this, accountId))
  }

  /**
   * Through the account's inbox, so a connection event is ordered against the account's own messages, and its
   * listeners, which reach the database, run on a slow-IO thread and not on the socket's event loop.
   */
  private fun publishInOrder(accountId: AccountId, event: Any) {
    inbox.onSessionChange(accountId) { events.publishEvent(event) }
  }
}
