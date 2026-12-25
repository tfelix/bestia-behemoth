package net.bestia.zone.socket

import io.github.oshai.kotlinlogging.KotlinLogging
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.SimpleChannelInboundHandler
import io.netty.handler.codec.DecoderException
import io.netty.handler.timeout.IdleState
import io.netty.handler.timeout.IdleStateEvent
import net.bestia.zone.session.AccountConnectedEvent
import net.bestia.zone.session.AccountDisconnectedEvent
import net.bestia.zone.session.AuthenticationProcessor
import net.bestia.zone.message.MessageHandlingFailedException
import net.bestia.zone.message.UnknownBnetMessageException
import net.bestia.protocol.AuthenticationProto
import net.bestia.protocol.AuthenticationSuccessProto
import net.bestia.protocol.EnvelopeProto
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

class ClientMessageHandler(
  private val handlerCtx: ClientMessageHandlerContext,
) : SimpleChannelInboundHandler<EnvelopeProto.Envelope>() {

  private val connectionUuid = UUID.randomUUID().toString()
  private var authTimeoutTask: ScheduledFuture<*>? = null
  private var accountId: Long? = null

  private val rateLimiter = MessageRateLimiter(
    handlerCtx.socketConfig.messageBurst,
    handlerCtx.socketConfig.messagesPerSecond
  )
  private var closing = false

  /** The login token of this connection is being checked, see [HandshakeLane]. */
  private var authenticating = false

  /**
   * Called when a new connection is opened.
   */
  override fun channelActive(ctx: ChannelHandlerContext) {
    // Schedule auth timeout for this specific connection
    authTimeoutTask = ctx.executor().schedule({
      if (accountId == null) {
        LOG.warn {
          "Client $connectionUuid authentication timeout after ${handlerCtx.socketConfig.authenticationTimeoutSeconds} seconds"
        }
        closing = true
        sendDisconnectMessageAndClose(ctx.channel())
      }
    }, handlerCtx.socketConfig.authenticationTimeoutSeconds, TimeUnit.SECONDS)

    // Addresses appear only at debug and below: production logs at info, where players' addresses must not be kept.
    // Lines above debug name the connection instead, and this one maps it to its address.
    LOG.debug { "Client $connectionUuid - ${ctx.channel().remoteAddress()} connected" }
  }

  /**
   * Called when a channel is closed or disconnected either by the client or because the
   * application explicitly closes the channel.
   */
  override fun channelInactive(ctx: ChannelHandlerContext) {
    authTimeoutTask?.cancel(false)

    LOG.debug { "Client $connectionUuid - ${ctx.channel().remoteAddress()} (player: $accountId) disconnected" }

    releaseAccount(ctx)
  }

  override fun channelRead0(ctx: ChannelHandlerContext, msg: EnvelopeProto.Envelope) {
    if (closing) {
      handlerCtx.traffic.ignoredAfterClose()
      return
    }

    // Disconnected rather than dropped: skipping arbitrary game messages would leave the client out of step.
    if (!rateLimiter.tryAcquire()) {
      closing = true
      LOG.warn { "Client $connectionUuid (player $accountId) exceeded the message rate, disconnecting" }
      sendDisconnectMessageAndClose(ctx.channel(), reason = "RATE_LIMITED")
      return
    }

    val currentAccountId = accountId
    if (currentAccountId != null) {
      // A newer login took the account over. Until this connection is closed, it must not act for the account.
      if (handlerCtx.channelRegistry.getChannel(currentAccountId) !== ctx.channel()) {
        handlerCtx.traffic.ignoredAfterTakeover()
        return
      }

      if (LOG.isTraceEnabled() && handlerCtx.logFilter.allows(msg)) {
        LOG.trace { "RX player $currentAccountId: $msg" }
      }

      handlerCtx.inbound.received(currentAccountId, msg)
    } else if (authenticating) {
      closing = true
      LOG.info { "Client $connectionUuid sent ${msg.messageCase} before its login was answered, disconnecting" }
      sendDisconnectMessageAndClose(ctx.channel())
    } else {
      // The only message expected before authentication is the authentication itself, and it carries the
      // login token - so this names the type and leaves the payload alone.
      LOG.debug { "RX client $connectionUuid - ${ctx.channel().remoteAddress()}: ${msg.messageCase}" }
      authenticateChannel(ctx, msg)
    }
  }

  override fun userEventTriggered(ctx: ChannelHandlerContext, evt: Any) {
    if (evt is IdleStateEvent && evt.state() == IdleState.READER_IDLE) {
      LOG.info { "Client $connectionUuid (player: $accountId) went silent, closing" }
      sendDisconnectMessageAndClose(ctx.channel(), reason = "IDLE_TIMEOUT")
      return
    }

    super.userEventTriggered(ctx, evt)
  }

  @Deprecated("Deprecated in Java")
  override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
    // Port scanners and clients that do not encrypt end up here. There is no channel to tell them anything on.
    if (cause is SSLException || cause.cause is SSLException) {
      LOG.info { "Client $connectionUuid (player: $accountId) broke the encryption: ${cause.message}" }
      authTimeoutTask?.cancel(false)
      releaseAccount(ctx)
      ctx.close()
      return
    }

    val reason = if (cause is UnknownBnetMessageException) {
      // The handshake already matched the protocol version, so this is a client bug or a forged message.
      LOG.warn { "Client $connectionUuid (player: $accountId) sent a message this zone cannot read: ${cause.message}" }
      "UNKNOWN_MESSAGE"
    } else if (cause is DecoderException) {
      // Anybody can send bytes that are no message, so this must not cost a stack trace in the log.
      LOG.info { "Client $connectionUuid (player: $accountId) sent bytes that are no message: ${cause.message}" }
      "UNREADABLE_BYTES"
    } else if (cause is IOException) {
      LOG.debug { "Client $connectionUuid (player: $accountId) lost its connection: ${cause.message}" }
      "CONNECTION_LOST"
    } else {
      // MessageHandlingFailedException already logged the original exception with this same code;
      // anything else reaching here (codec errors, raw IO failures, ...) hasn't been logged yet, so
      // mint a fresh code to still give the client-facing error something to reference in a report.
      val errorCode = (cause as? MessageHandlingFailedException)?.errorCode ?: UUID.randomUUID().toString()
      LOG.error(cause) { "Connection error [errorCode=$errorCode], closing connection" }

      // This is the connection's HTTP-500 equivalent: don't leak internals to the client, but keep
      // the errorCode traceable back to the server log entry above for debugging.
      "INTERNAL_SERVER_ERROR:$errorCode"
    }

    // Cancel auth timeout task
    authTimeoutTask?.cancel(false)

    releaseAccount(ctx)

    sendDisconnectMessageAndClose(ctx.channel(), reason = reason)
  }

  private fun authenticateChannel(
    ctx: ChannelHandlerContext,
    msg: EnvelopeProto.Envelope,
  ) {
    if (msg.hasAuthentication() && msg.authentication.protocolVersion != CURRENT_PROTOCOL_VERSION) {
      LOG.info {
        "Client $connectionUuid speaks protocol " +
          "${msg.authentication.protocolVersion}, this zone speaks $CURRENT_PROTOCOL_VERSION"
      }
      sendDisconnectMessageAndClose(ctx.channel(), reason = "PROTOCOL_MISMATCH")
      return
    }

    authenticating = true
    handlerCtx.handshakes.execute {
      val result = handlerCtx.authProcessor.authenticate(msg)
      ctx.executor().execute { finishAuthentication(ctx, result) }
    }
  }

  private fun finishAuthentication(ctx: ChannelHandlerContext, result: AuthenticationProcessor.Authentication) {
    // The client may have left, or run into the timeout, while its token was checked.
    if (closing || !ctx.channel().isActive) return
    authenticating = false

    when (result) {
      is AuthenticationProcessor.AuthenticationFailed -> handleAuthenticationFailed(ctx)
      is AuthenticationProcessor.AuthenticationSuccess -> handleAuthenticationSuccess(ctx, result)
    }
  }

  private fun handleAuthenticationSuccess(
    ctx: ChannelHandlerContext,
    result: AuthenticationProcessor.AuthenticationSuccess,
  ) {
    // Cancel auth timeout since authentication was successful
    authTimeoutTask?.cancel(false)

    // Gate: refuse logins until the zone has finished loading (entity reload, world gen, ...).
    if (!handlerCtx.zoneReadinessService.isReady()) {
      LOG.info { "Zone not ready yet, rejecting login for account ${result.accountId}" }
      sendDisconnectMessageAndClose(ctx.channel(), reason = "SERVER_NOT_READY")
      return
    }

    accountId = result.accountId
    handlerCtx.traffic.loggedIn()
    takeOverAccount(ctx, result.accountId)
    ctx.pipeline().fireUserEventTriggered(EnvelopeFrameDecoder.Authenticated)

    LOG.debug { "Client ${ctx.channel().remoteAddress()} authed as player ${result.accountId}" }

    // After the takeover, which forgets the ticket of the connection it displaces.
    val authSuccess = AuthenticationSuccessProto.AuthenticationSuccess
      .newBuilder()
      .setServerVersion("behemoth/${handlerCtx.version}")
      .setHttpTicket(handlerCtx.httpTicketService.mint(result.accountId))
    // TODO Send the available permissions to the client
    // .setPermissions(AuthenticationSuccessProto.ClientPermissions.REGULAR)

    val envelope = EnvelopeProto.Envelope.newBuilder()
      .setAuthenticationSuccess(authSuccess)
      .build()

    ctx.channel().writeAndFlush(envelope)

    handlerCtx.inbound.connected(result.accountId, result.authorities)
  }

  /**
   * Claims the account for this connection, terminating whatever connection already held it.
   *
   * An account must only ever have one live connection: the session state and the master entity in the
   * world are keyed by account, so two sockets acting as one account would fight over the same entity.
   * The newcomer wins rather than being refused, because the common cause is a client whose old socket
   * is already dead in a way the server has not noticed yet — refusing would lock the player out until
   * the stale connection timed out.
   *
   * The displaced connection's teardown is queued from here rather than left to its own
   * [channelInactive]: its session must be gone before [AccountConnectedEvent] below announces ours, and
   * the account's inbox runs the two in the order they were queued. `channelInactive` runs later on a
   * different event loop with no ordering guarantee at all.
   */
  private fun takeOverAccount(ctx: ChannelHandlerContext, accountId: Long) {
    val displaced = handlerCtx.channelRegistry.registerChannel(accountId, ctx.channel())

    if (displaced == null || displaced === ctx.channel()) {
      return
    }

    LOG.info { "Account $accountId logged in on $connectionUuid while already connected - terminating the older connection" }

    handlerCtx.traffic.tookOver()
    handlerCtx.inbound.disconnected(accountId)
    sendDisconnectMessageAndClose(displaced, reason = "OTHER_CONNECTION")
  }

  /**
   * Runs the account teardown for this connection, if it still owns the account.
   *
   * A connection that a newer login already displaced (see [takeOverAccount]) must stay silent here:
   * its teardown has already been published on its behalf, and publishing a second
   * [AccountDisconnectedEvent] would deactivate the session of the connection that replaced it.
   */
  private fun releaseAccount(ctx: ChannelHandlerContext) {
    val id = accountId ?: return

    if (handlerCtx.channelRegistry.unregisterChannel(id, ctx.channel())) {
      handlerCtx.inbound.disconnected(id)
    }
  }

  private fun handleAuthenticationFailed(ctx: ChannelHandlerContext) {
    LOG.warn { "Client $connectionUuid auth handshake failed" }
    sendDisconnectMessageAndClose(ctx.channel())
  }

  private fun sendDisconnectMessageAndClose(channel: io.netty.channel.Channel, reason: String = "AUTH_FAILED") {
    DisconnectNotice.sendAndClose(channel, reason, handlerCtx.traffic)
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
    private val CURRENT_PROTOCOL_VERSION = AuthenticationProto.ProtocolVersion.PROTOCOL_VERSION_CURRENT.number
  }
}
