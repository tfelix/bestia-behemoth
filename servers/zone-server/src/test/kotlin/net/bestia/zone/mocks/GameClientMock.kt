package net.bestia.zone.mocks

import net.bestia.account.Authority
import net.bestia.zone.session.AccountConnectedEvent
import net.bestia.zone.session.ClientInbound
import net.bestia.zone.message.CMSG
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.message.SMSG
import net.bestia.zone.master.net.SelectMasterCMSG
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.message.InMessageProcessor
import org.springframework.context.ApplicationEventPublisher
import java.lang.IllegalStateException
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.reflect.KClass

/**
 * A mock client which cuts out the message serialization and de-serialization and can be used to send and receive the
 * internal messages.
 */
class GameClientMock(
  val connectedPlayerId: Long,
  private val inMessageProcessor: InMessageProcessor,
  private val inbox: AccountTaskExecutor,
  private val inbound: ClientInbound,
  private val applicationEventPublisher: ApplicationEventPublisher,
  private val rxBuffer: MutableList<SMSG>,
  // Authorities granted to the mocked client. Defaults to all so authority-gated commands work.
  private val authorities: Set<Authority> = Authority.entries.toSet()
) {

  private var isConnected = false

  fun connect(selectMasterId: Long? = null) {
    if (!isConnected) {
      isConnected = true
      val accountConnectedEvent = AccountConnectedEvent(
        source = this,
        accountId = connectedPlayerId,
        authorities = authorities,
      )
      publishInOrder(accountConnectedEvent)

      if (selectMasterId != null) {
        sendMessage(SelectMasterCMSG(connectedPlayerId, selectMasterId))
      }
    }
  }

  /** Through the account's inbox like a real connection, and back once the handler has run. */
  fun sendMessage(msg: CMSG) {
    inMessageProcessor.submit(msg).get(SERVER_TIMEOUT.toSeconds(), TimeUnit.SECONDS)
  }

  /** What [net.bestia.zone.socket.ClientMessageHandler] does with a connection event. */
  private fun publishInOrder(event: Any) {
    inbox.onSessionChange(connectedPlayerId) { applicationEventPublisher.publishEvent(event) }
      .get(SERVER_TIMEOUT.toSeconds(), TimeUnit.SECONDS)
  }

  fun clearMessages() {
    synchronized(rxBuffer) { rxBuffer.clear() }
  }

  /**
   * A copy taken under the buffer's own lock.
   *
   * The buffer is a `Collections.synchronizedList`, which guards each operation but *not* iteration - and the
   * server writes to it from the zone tick and from the IO lane while the test thread reads.
   */
  private fun received(): List<SMSG> = synchronized(rxBuffer) { rxBuffer.toList() }

  fun <T : SMSG> tryGetLastReceived(type: KClass<T>): T? {
    return received().filterIsInstance(type.java).lastOrNull()
  }

  /** Unlike [tryGetLastReceived], checks the whole buffer rather than only the most recent message
   * of [type] - useful when unrelated background traffic (e.g. periodic regen) of the same type
   * may arrive after the message under test. */
  fun <T : SMSG> receivedAny(type: KClass<T>, predicate: (T) -> Boolean): Boolean {
    return received().filterIsInstance(type.java).any(predicate)
  }

  /** How many messages of [type] in the buffer match [predicate], for a burst like a multi-hit skill. */
  fun <T : SMSG> countReceived(type: KClass<T>, predicate: (T) -> Boolean): Int {
    return received().filterIsInstance(type.java).count(predicate)
  }

  /** The most recent entity message of [type] about [entityId], when other entities send the same type. */
  fun <T : EntitySMSG> tryGetLastReceivedFor(type: KClass<T>, entityId: Long): T? {
    return received().filterIsInstance(type.java).lastOrNull { it.entityId == entityId }
  }

  fun <T : SMSG> getLastReceived(type: KClass<T>): T {
    return tryGetLastReceived(type) ?: throw IllegalStateException("No message of type $type in buffer")
  }

  fun disconnect() {
    if (isConnected) {
      inbound.disconnected(connectedPlayerId)
      // The inbox runs in order, so once this has run the disconnect has been handled.
      inbox.onSessionChange(connectedPlayerId) { }.get(SERVER_TIMEOUT.toSeconds(), TimeUnit.SECONDS)
      isConnected = false
    }
  }

  companion object {
    /**
     * How long a test waits for the server, for a reply and for a condition alike.
     *
     * Ticks stretch to seconds when another build shares the machine, and a handler needs one tick per world
     * lease. Generous on purpose: it only costs time when a test fails anyway.
     */
    val SERVER_TIMEOUT: Duration = Duration.ofSeconds(30)
  }
}