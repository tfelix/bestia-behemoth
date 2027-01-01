package net.bestia.zone.socket

import io.github.oshai.kotlinlogging.KotlinLogging
import io.netty.buffer.ByteBuf
import io.netty.buffer.ByteBufAllocator
import io.netty.channel.Channel
import net.bestia.zone.message.SMSG
import net.bestia.zone.message.StateBatchSMSG
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import net.bestia.zone.message.ClientSockets
import net.bestia.zone.message.OutMessageHandler
import net.bestia.zone.message.SharedSMSG

@Component
@Profile("!no-socket")
class ChannelRegistry(
  config: SocketServerConfig,
  private val traffic: SocketTraffic = SocketTraffic(),
) : ClientSockets {

  private val logFilter = EnvelopeLogFilter(config.filterLogMessages)

  private val channelsByAccountId = ConcurrentHashMap<Long, Channel>()

  /**
   * Makes [channel] the account's one live connection and returns whichever channel it displaced,
   * or null if the account had none.
   *
   * The swap is a single atomic put on purpose: when two clients race to log in as the same account
   * they may be on different event loops, and this guarantees exactly one of them ends up registered
   * while the other is handed back to its displacer to be terminated. Checking-then-putting would let
   * both come away believing they own the account, leaving an orphaned socket that receives nothing
   * yet can still send commands.
   */
  fun registerChannel(accountId: Long, channel: Channel): Channel? {
    val displaced = channelsByAccountId.put(accountId, channel)
    LOG.debug { "Registered channel for account: $accountId" }

    return displaced
  }

  /**
   * Drops [channel]'s registration, but only while it is still the account's registered channel, and
   * reports whether this call was the one that removed it.
   *
   * The registration doubles as the ownership token for disconnect cleanup. A channel that a newer
   * login already displaced (see [registerChannel]) must not run the account's teardown a second
   * time — by then the teardown would hit the session belonging to the connection that replaced it.
   */
  fun unregisterChannel(accountId: Long, channel: Channel): Boolean {
    // Channel does not override equals, so this is an identity comparison - which is what we want.
    val removed = channelsByAccountId.remove(accountId, channel)

    if (removed) {
      LOG.debug { "Removed channel registration for account: $accountId" }
    } else {
      LOG.debug { "Channel for account $accountId was already replaced, leaving the registration alone" }
    }

    return removed
  }

  fun getChannel(accountId: Long): Channel? = channelsByAccountId[accountId]

  /** Accounts with a registered connection, without copying the key set as [connectedAccountIds] does. */
  val connectedCount: Int
    get() {
      return channelsByAccountId.size
    }

  override fun disconnect(accountId: Long, reason: String): Boolean {
    val channel = getChannel(accountId) ?: return false

    DisconnectNotice.sendAndClose(channel, reason, traffic)
    LOG.info { "Disconnected account $accountId: $reason" }

    return true
  }

  /**
   * A snapshot, deliberately: the keys of a [ConcurrentHashMap] are a live view, and a caller iterating one
   * while sending would be racing every login and logout in the process.
   */
  override val connectedAccountIds: Set<Long> get() = channelsByAccountId.keys.toSet()

  /** The same test [sendMessage] makes before giving up, without copying the whole key set to make it. */
  override fun isConnected(playerId: Long): Boolean = getChannel(playerId)?.isActive == true

  override fun sendMessage(playerId: Long, outMessage: SMSG) {
    val channel = getChannel(playerId)
    if (channel == null || !channel.isActive) {
      // Routine for an account that just left: whatever the tick was sending it still arrives here.
      LOG.debug { "No active channel for player $playerId found" }
      return
    }

    channel.writeAndFlush(outgoing(playerId, channel, outMessage))
  }

  /**
   * One flush for the whole batch, which is the only reason this overload exists - see
   * [OutMessageHandler.sendMessages]. The batch goes to the channel's event loop as one task: a task per
   * message would be most of what sending to a crowd costs the tick.
   */
  override fun sendMessages(playerId: Long, outMessages: Collection<SMSG>) {
    if (outMessages.isEmpty()) return

    val channel = getChannel(playerId)
    if (channel == null || !channel.isActive) {
      LOG.debug { "No active channel for player $playerId found" }
      return
    }

    val outgoing = outMessages.map { outgoing(playerId, channel, it) }
    onEventLoop(channel) {
      outgoing.forEach { channel.write(it) }
      channel.flush()
    }
  }

  private fun onEventLoop(channel: Channel, task: () -> Unit) {
    val loop = channel.eventLoop()
    if (loop.inEventLoop()) {
      task()
      return
    }

    try {
      loop.execute(task)
    } catch (e: RejectedExecutionException) {
      LOG.debug { "The socket server is shutting down; dropped a batch for ${channel.remoteAddress()}" }
    }
  }

  override fun shared(message: SMSG): SMSG {
    return message as? SharedSMSG ?: SharedSMSG(message)
  }

  /** Serialises [outMessage] once, however many accounts it goes to. */
  override fun broadcast(playerIds: Collection<Long>, outMessage: SMSG) {
    if (playerIds.isEmpty()) return

    val envelope = outMessage.toBnetEnvelope()
    val framed = EnvelopeFraming.frame(ByteBufAllocator.DEFAULT, envelope)
    val bytes = framed.readableBytes()
    val recipients = writeFramed(playerIds, framed, skipBusy = false)
    repeat(recipients) { traffic.sent(envelope.messageCase, bytes) }

    if (LOG.isTraceEnabled() && logFilter.allows(envelope)) {
      LOG.trace { "TX players: $playerIds: $envelope" }
    }
  }

  /**
   * Writes a retained duplicate of [framed] to each account's live channel and releases [framed]. A duplicate
   * shares the memory, so each recipient costs a refcount, not a copy.
   *
   * @param skipBusy also skips a channel that is not writable, for a caller that sends again later
   * @return how many accounts it was written to
   */
  fun writeFramed(accountIds: Collection<Long>, framed: ByteBuf, skipBusy: Boolean): Int {
    var written = 0
    try {
      for (accountId in accountIds) {
        val channel = getChannel(accountId)

        if (channel == null || !channel.isActive) {
          LOG.debug { "No active channel for account $accountId; skipping a framed message" }
          continue
        }

        if (skipBusy && !channel.isWritable) {
          LOG.debug { "Channel for account $accountId is not writable; skipping a framed message" }
          continue
        }

        channel.writeAndFlush(framed.retainedDuplicate())
        written++
      }
    } finally {
      // Each duplicate holds its own reference until its write completes.
      framed.release()
    }

    return written
  }

  /** Framed here: the frame is this node's wire format, the envelope bytes are the same on every node. */
  override fun writeEncoded(accountIds: Collection<Long>, envelope: ByteArray, skipBusy: Boolean): Int {
    return writeFramed(accountIds, EnvelopeFraming.frame(ByteBufAllocator.DEFAULT, envelope), skipBusy)
  }

  /** What to write for [outMessage]. Anything that may still change is read here, on the sender's thread. */
  private fun outgoing(playerId: Long, channel: Channel, outMessage: SMSG): Any {
    val outgoing: Any = when (outMessage) {
      // Framed and counted by StateBatchEncoder.
      is StateBatchSMSG -> outMessage

      // Framed and counted by SharedEventEncoder, which finds the envelope built.
      is SharedSMSG -> outMessage.also { it.toBnetEnvelope() }

      else -> outMessage.toBnetEnvelope().also { traffic.sent(it.messageCase, EnvelopeFraming.frameSize(it)) }
    }

    if (LOG.isTraceEnabled()) {
      val envelope = outMessage.toBnetEnvelope()
      if (logFilter.allows(envelope)) {
        LOG.trace { "TX player: $playerId - ${channel.remoteAddress()}: $envelope" }
      }
    }

    return outgoing
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
