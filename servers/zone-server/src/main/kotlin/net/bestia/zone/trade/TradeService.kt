package net.bestia.zone.trade

import net.bestia.zone.session.AccountLeftNodeEvent
import net.bestia.zone.ecs.core.EntityIdGenerator
import net.bestia.zone.ecs.core.SnowflakeEntityIdGenerator
import net.bestia.zone.entity.GameMetrics
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.session.AccountDisconnectedEvent
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.account.persistence.findByIdOrThrow
import net.bestia.zone.skill.BasicSkillGate
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.entity.ecs.DeadActionGuard
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.LiveInventoryMirror
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.trade.ecs.Trading
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.container.ReservedItem
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import org.springframework.context.event.EventListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import org.springframework.core.annotation.Order
import net.bestia.zone.master.bestia.OwnedBestiasPublisher
import net.bestia.zone.util.PlayerBestiaId
import java.time.Clock

/**
 * Face-to-face trading between two players.
 *
 * ### The shape of it
 *
 * Sessions live in memory here, the way party invitations do. What is durable is narrower, and deliberately
 * so: the moment an item is offered it is *reserved in place* on its owner's container
 * ([InventoryService.reserveForTrade]) and taken out of the live ECS inventory, so it can no longer be
 * dropped, eaten or spent on a craft while it sits in the window. The row never leaves its owner, which is
 * what makes crash recovery a single column update rather than a reconciliation.
 *
 * The exchange itself is one transaction ([InventoryService.settleTrade]) and happens once, at the end. Up to
 * that point nothing has changed hands, so every way a trade can end without one - declined, cancelled,
 * walked apart, disconnected, failed to commit - is the same operation: give the reservations back.
 *
 * ### Ordering
 *
 * Every transition runs inside `synchronized(session)`, because messages arrive on IO threads while the
 * range sweep runs on the tick thread. Work that touches the database or a world scope stays outside that
 * block where it can, and is handed to [AsyncJobExecutor] when the caller is the tick thread.
 *
 * **Nothing here ever holds a session monitor while waiting for a world scope.** That is what makes it safe
 * for the tick thread - which lends the world only between its own tasks - to take a session monitor on its
 * way through [handleTradeInterrupted]. Every method below alternates the two rather than nesting them;
 * nesting a `world.modify` inside a `synchronized(session)` would close the cycle and hang the server.
 */
@Service
class TradeService(
  private val world: WorldView,
  private val connectionInfoService: ConnectionInfoService,
  private val masterRepository: MasterRepository,
  private val inventoryService: InventoryService,
  private val outMessageProcessor: OutMessageProcessor,
  private val basicSkillGate: BasicSkillGate,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val deadActionGuard: DeadActionGuard,
  private val itemTemplates: ItemTemplateRegistry,
  private val bestiaTransfer: BestiaTradeTransfer,
  private val tradeSettlement: TradeSettlement,
  private val ownedBestias: OwnedBestiasPublisher,
  private val metrics: GameMetrics = GameMetrics(),
  private val clock: Clock = Clock.systemUTC(),
  private val ids: EntityIdGenerator = SnowflakeEntityIdGenerator(),
  private val liveBags: LiveInventoryMirror = LiveInventoryMirror(world),
  /** Null where no other node can host a trade. */
  private val distant: DistantTrades? = null,
) {

  private val sessions = ConcurrentHashMap<Long, TradeSession>()

  /**
   * Which trade an account is tied up in, pending or open. Claimed with `putIfAbsent`, which is what makes
   * two people asking the same player at the same moment resolve to one trade rather than two.
   */
  private val tradeByAccount = ConcurrentHashMap<AccountId, Long>()


  // ------------------------------------------------------------------ opening

  /**
   * Asks the player behind [targetEntityId] to trade.
   *
   * [targetEntityId] is the one client-supplied entity id this feature accepts, and it is checked rather than
   * trusted: it has to name a live entity some account is currently driving, that account has to be somebody
   * else, and the two have to be within reach.
   */
  fun requestTrade(accountId: AccountId, targetEntityId: EntityId) {
    if (!basicSkillGate.mayTrade(accountId)) {
      deny(accountId, OpError.BASIC_SKILL_TRADE_LOCKED)
      return
    }

    val requesterEntityId = try {
      connectionInfoService.getActiveEntityId(accountId)
    } catch (e: Exception) {
      LOG.warn(e) { "Account $accountId asked to trade without an active entity" }
      return
    }

    if (requesterEntityId == targetEntityId) {
      LOG.warn { "Account $accountId asked to trade with itself" }
      return
    }

    if (world.read { deadActionGuard.refuses(this, requesterEntityId, "ask for a trade") }) {
      return
    }

    // A trade reserves and settles against the master's container, so its live side has to be the master's bag
    // too; a bestia hands its goods to the master first. The sides are fixed here, so switching later is harmless.
    if (!world.read { has(requesterEntityId, Master::class) }) {
      deny(accountId, OpError.TRADE_NEEDS_MASTER)
      return
    }

    val targetAccountId = world.read { get(targetEntityId, Account::class)?.accountId }
    if (targetAccountId == null || targetAccountId == accountId) {
      deny(accountId, OpError.TRADE_TARGET_UNAVAILABLE)
      return
    }

    val targetNode = world.read { ghostOwnerOf(targetEntityId) }
    if (targetNode != null) {
      requestDistantTrade(accountId, requesterEntityId, targetAccountId, targetEntityId, targetNode)
      return
    }

    // The clicked entity has to be the one they are actually driving; anything else is a stale id from a
    // client that has not caught up with them switching bestia.
    val targetActive = try {
      connectionInfoService.getActiveEntityId(targetAccountId)
    } catch (_: Exception) {
      null
    }

    val targetIsMaster = world.read { has(targetEntityId, Master::class) }
    if (targetActive != targetEntityId || !targetIsMaster || !basicSkillGate.mayTrade(targetAccountId)) {
      deny(accountId, OpError.TRADE_TARGET_UNAVAILABLE)
      return
    }

    if (!withinReach(requesterEntityId, targetEntityId)) {
      deny(accountId, OpError.TRADE_OUT_OF_RANGE)
      return
    }

    val tradeId = ids.nextId()

    if (!claim(accountId, targetAccountId, tradeId)) {
      deny(accountId, OpError.TRADE_TARGET_UNAVAILABLE)
      return
    }

    val session = try {
      TradeSession(
        tradeId = tradeId,
        requester = sideFor(accountId, requesterEntityId),
        target = sideFor(targetAccountId, targetEntityId),
      )
    } catch (e: Exception) {
      LOG.warn(e) { "Could not open trade $tradeId between $accountId and $targetAccountId" }
      release(accountId, targetAccountId, tradeId)
      deny(accountId, OpError.TRADE_TARGET_UNAVAILABLE)
      return
    }

    sessions[tradeId] = session

    outMessageProcessor.sendToPlayer(
      targetAccountId,
      TradeRequestSMSG(tradeId, requesterEntityId, session.requester.masterName)
    )

    LOG.debug { "Trade $tradeId requested by $accountId of $targetAccountId" }
  }

  /**
   * A target another node simulates: its own node says whether it is free and who it is, and ties it to the trade.
   * This node hosts the trade and reads the target from its ghost.
   */
  private fun requestDistantTrade(
    accountId: AccountId,
    requesterEntityId: EntityId,
    targetAccountId: AccountId,
    targetEntityId: EntityId,
    targetNode: Int,
  ) {
    val distant = distant
    if (distant == null || !withinReach(requesterEntityId, targetEntityId)) {
      deny(accountId, if (distant == null) OpError.TRADE_TARGET_UNAVAILABLE else OpError.TRADE_OUT_OF_RANGE)
      return
    }

    val tradeId = ids.nextId()
    if (!claim(accountId, targetAccountId, tradeId)) {
      deny(accountId, OpError.TRADE_TARGET_UNAVAILABLE)
      return
    }

    val target = distant.claim(targetNode, TradeClaim(tradeId, targetAccountId, targetEntityId))
    if (!target.isTaken) {
      release(accountId, targetAccountId, tradeId)
      deny(accountId, OpError.TRADE_TARGET_UNAVAILABLE)
      return
    }

    val session = TradeSession(
      tradeId = tradeId,
      requester = sideFor(accountId, requesterEntityId),
      target = TradeSession.Side(targetAccountId, target.masterId, targetEntityId, target.masterName),
      targetNode = targetNode,
    )
    sessions[tradeId] = session

    outMessageProcessor.sendToPlayer(
      targetAccountId,
      TradeRequestSMSG(tradeId, requesterEntityId, session.requester.masterName)
    )
  }

  /** For the node that hosts a trade with a player of this node. The answer is refused when the player is not free. */
  fun tieToDistantTrade(claim: TradeClaim): TradeClaim.Answer {
    val playsIt = runCatching { connectionInfoService.getActiveEntityId(claim.accountId) }.getOrNull() == claim.entityId
    val isMaster = world.read { has(claim.entityId, Master::class) && !isGhost(claim.entityId) }
    if (!playsIt || !isMaster || !basicSkillGate.mayTrade(claim.accountId)) return TradeClaim.Answer.REFUSED

    if (tradeByAccount.putIfAbsent(claim.accountId, claim.tradeId) != null) return TradeClaim.Answer.REFUSED

    return try {
      val side = sideFor(claim.accountId, claim.entityId)
      TradeClaim.Answer(side.masterId, side.masterName)
    } catch (e: Exception) {
      tradeByAccount.remove(claim.accountId, claim.tradeId)
      throw e
    }
  }

  fun untieFromDistantTrade(tradeId: Long, accountId: AccountId) {
    tradeByAccount.remove(accountId, tradeId)
  }

  fun untieFromTradesOf(hostNodeId: Int) {
    tradeByAccount.values.removeIf { !sessions.containsKey(it) && distant?.hostOf(it) == hostNodeId }
  }

  /**
   * A trade this node does not host: what its player does goes to the node that does. Only for the trade the
   * account is tied to, so a made-up trade id sends nothing.
   */
  private fun sendToHost(command: TradeCommand) {
    val distant = distant ?: return
    if (tradeByAccount[command.accountId] != command.tradeId || !distant.isHostedElsewhere(command.tradeId)) return

    distant.sendToHost(command)
  }

  /** Answers the prompt. Only the asked player may answer it, and only once. */
  fun answerRequest(accountId: AccountId, tradeId: Long, accept: Boolean) {
    val session = sessions[tradeId] ?: return sendToHost(TradeCommand.Answer(accountId, tradeId, accept))

    // Outside the session monitor: the guard takes the world lock.
    if (accept && world.read { deadActionGuard.refuses(this, session.target.entityId, "accept a trade") }) {
      return
    }

    val opened = synchronized(session) {
      if (session.status != TradeStatus.PENDING || accountId != session.target.accountId) {
        return
      }

      session.status = if (accept) TradeStatus.OPEN else TradeStatus.CLOSED
      accept
    }

    if (!opened) {
      finish(session, TradeEndReason.DECLINED, byAccountId = accountId)
      return
    }

    session.sides().forEach { side ->
      val partner = session.partnerOf(side)
      // Not on a ghost: the node that simulates the partner does not know this mark and would never take it off.
      world.modify(side.entityId) { id -> if (!isGhost(id)) add(id, Trading(tradeId, partner.entityId)) }
    }

    pushState(session)

    LOG.debug { "Trade $tradeId accepted by $accountId" }
  }

  // ------------------------------------------------------------------- offers

  /**
   * Puts an item into the caller's side of the window.
   *
   * The durable commit comes first and decides which physical item leaves, then the live inventory is brought
   * into line - the ordering `DropItemHandler` established, and the one that does not duplicate the item if
   * the process dies in between. The commit runs outside the world scope, because a lease must not wait on the
   * database; a concurrent drop of the same item is settled there too, by whichever claims the row first.
   */
  fun offerItem(accountId: AccountId, tradeId: Long, playerItemId: Long, amount: Int) {
    val session = sessions[tradeId] ?: return sendToHost(TradeCommand.OfferItem(accountId, tradeId, playerItemId, amount))

    val side = synchronized(session) {
      if (session.status != TradeStatus.OPEN) {
        null
      } else {
        session.sideOf(accountId)?.takeUnless { it.locked }
      }
    }

    // An honest client offers nothing while locked and nothing it does not hold, so re-sending the truth is
    // both the correction and the whole answer - no code of its own for a state only a broken client reaches.
    if (side == null || amount <= 0 || world.read { deadActionGuard.refuses(this, side.entityId, "offer an item") }) {
      resendTo(session, accountId)
      return
    }

    if (synchronized(session) { side.lineCount() } >= MAX_OFFER_LINES) {
      deny(accountId, OpError.TRADE_OFFER_FULL)
      return
    }

    val held = world.read {
      val worn = get(side.entityId, Equipment::class)
      get(side.entityId, Inventory::class)?.byPlayerItemId(playerItemId)
        ?.takeUnless { it.equipped || worn?.isWorn(it.uniqueId) == true }
    }
    if (held == null || held.amount < amount) {
      LOG.warn { "Trade $tradeId: master ${side.masterId} offered ${amount}x of item $playerItemId it does not hold unworn" }
      resendTo(session, accountId)
      return
    }
    if (itemTemplates.isBound(held.itemId)) {
      deny(accountId, OpError.ITEM_BOUND)
      return
    }

    val reserved = inventoryService.reserveForTrade(side.masterId, tradeId, held.itemId, held.uniqueId, amount, held.provenance)
    if (reserved == null) {
      resendTo(session, accountId)
      return
    }

    if (!liveBags.take(side.entityId, reserved)) {
      // The durable side gave the item up but the live mirror disagrees about holding it. Put it back rather
      // than let the two drift; the player sees the offer simply not appear.
      inventoryService.releaseTradeReservation(side.masterId, tradeId, reserved.offerSlotId)
      LOG.warn {
        "Trade $tradeId: master ${side.masterId} reserved item ${reserved.itemId} " +
                "that its live inventory does not hold"
      }
      resendTo(session, accountId)
      return
    }

    val recorded = synchronized(session) {
      if (session.status == TradeStatus.OPEN) {
        side.offer += reserved
        session.clearReadiness()
        true
      } else {
        false
      }
    }

    if (!recorded) {
      // A cancel ended the trade while the item was being reserved, and gave back only the lines it could see.
      giveBack(side, session.tradeId, reserved)
      return
    }

    pushState(session)
  }

  /** Null from the release means the cancel got to this line after all, and gave it back itself. */
  private fun giveBack(side: TradeSession.Side, tradeId: Long, reserved: ReservedItem) {
    val released = inventoryService.releaseTradeReservation(side.masterId, tradeId, reserved.offerSlotId) ?: return
    liveBags.grant(side.entityId, listOf(released))
  }

  /** Takes one line back out of the caller's own offer. */
  fun retractItem(accountId: AccountId, tradeId: Long, offerSlotId: Long) {
    val session = sessions[tradeId] ?: return sendToHost(TradeCommand.RetractItem(accountId, tradeId, offerSlotId))

    val side = synchronized(session) {
      if (session.status != TradeStatus.OPEN) {
        null
      } else {
        session.sideOf(accountId)
          ?.takeUnless { it.locked }
          ?.takeIf { held -> held.offer.any { it.offerSlotId == offerSlotId } }
      }
    }

    if (side == null) {
      resendTo(session, accountId)
      return
    }

    val released = inventoryService.releaseTradeReservation(side.masterId, tradeId, offerSlotId)
    if (released == null) {
      resendTo(session, accountId)
      return
    }

    liveBags.grant(side.entityId, listOf(released))

    synchronized(session) {
      side.offer.removeIf { it.offerSlotId == offerSlotId }
      session.clearReadiness()
    }

    pushState(session)
  }

  /**
   * Puts one of the caller's party bestias into their side of the window. Unlike an item it stays in the world,
   * and theirs, until the trade goes through: nothing is reserved, so nothing needs giving back. What it carries
   * goes with it, which the caller has to have agreed to in [acceptCarriedItems].
   */
  fun offerBestia(accountId: AccountId, tradeId: Long, entityId: EntityId, acceptCarriedItems: Boolean) {
    val session = sessions[tradeId] ?: return sendToHost(TradeCommand.OfferBestia(accountId, tradeId, entityId, acceptCarriedItems))

    val side = synchronized(session) {
      if (session.status != TradeStatus.OPEN) null else session.sideOf(accountId)?.takeUnless { it.locked }
    }
    if (side == null || world.read { deadActionGuard.refuses(this, side.entityId, "offer a bestia") }) {
      resendTo(session, accountId)
      return
    }

    // A bestia changes hands inside one world. Across two nodes it would have to leave one and arrive in the other.
    if (session.targetNode != null) {
      deny(accountId, OpError.TRADE_BESTIA_UNAVAILABLE)
      return
    }

    val offered = when (val offer = bestiaTransfer.describe(side.masterId, entityId)) {
      is BestiaTradeTransfer.Offer.Refused -> {
        if (offer.reason == BestiaTradeTransfer.Reason.UNAVAILABLE) {
          deny(accountId, OpError.TRADE_BESTIA_UNAVAILABLE)
        } else {
          LOG.warn { "Trade $tradeId: master ${side.masterId} offered entity $entityId, not a party bestia of theirs" }
          resendTo(session, accountId)
        }
        return
      }
      is BestiaTradeTransfer.Offer.Offered -> offer.bestia
    }

    if (!offered.bag.isEmpty && !acceptCarriedItems) {
      deny(accountId, OpError.TRADE_BESTIA_CARRIES_ITEMS, offered.bag.count.toString())
      return
    }

    var full = false
    val recorded = synchronized(session) {
      when {
        session.status != TradeStatus.OPEN || side.locked -> false
        side.offeredBestias.any { it.playerBestiaId == offered.playerBestiaId } -> false
        side.lineCount() >= MAX_OFFER_LINES -> {
          full = true
          false
        }
        else -> {
          side.offeredBestias += offered
          session.clearReadiness()
          true
        }
      }
    }

    when {
      recorded -> pushState(session)
      full -> deny(accountId, OpError.TRADE_OFFER_FULL)
      else -> resendTo(session, accountId)
    }
  }

  /** Takes one of the caller's bestias back out of their offer. It never left them, so there is nothing to return. */
  fun retractBestia(accountId: AccountId, tradeId: Long, playerBestiaId: PlayerBestiaId) {
    val session = sessions[tradeId] ?: return

    val retracted = synchronized(session) {
      val side = session.sideOf(accountId)
      if (session.status != TradeStatus.OPEN || side == null || side.locked) {
        false
      } else {
        side.offeredBestias.removeIf { it.playerBestiaId == playerBestiaId }.also { if (it) session.clearReadiness() }
      }
    }

    if (retracted) pushState(session) else resendTo(session, accountId)
  }

  // -------------------------------------------------------------- finalisation

  /**
   * Locks or unlocks the caller's side.
   *
   * Unlocking stops working once both sides are locked: from there the contents are frozen and the only moves
   * left are confirming and cancelling, which is what keeps a confirmation from racing an unlock.
   */
  fun setLock(accountId: AccountId, tradeId: Long, locked: Boolean) {
    val session = sessions[tradeId] ?: return sendToHost(TradeCommand.Lock(accountId, tradeId, locked))

    val changed = synchronized(session) {
      val side = session.sideOf(accountId) ?: return
      if (session.status != TradeStatus.OPEN && session.status != TradeStatus.LOCKED) return
      if (session.status == TradeStatus.LOCKED && !locked) {
        false
      } else {
        side.locked = locked
        session.status = if (session.bothLocked) TradeStatus.LOCKED else TradeStatus.OPEN
        true
      }
    }

    if (!changed) {
      resendTo(session, accountId)
      return
    }

    pushState(session)
  }

  /** The final commitment. Runs the exchange once both sides have given it. */
  fun confirm(accountId: AccountId, tradeId: Long) {
    val session = sessions[tradeId] ?: return sendToHost(TradeCommand.Confirm(accountId, tradeId))

    // Outside the session monitor: the guard takes the world lock.
    val confirmer = session.sideOf(accountId) ?: return
    if (world.read { deadActionGuard.refuses(this, confirmer.entityId, "confirm a trade") }) {
      return
    }

    val readyToSettle = synchronized(session) {
      val side = session.sideOf(accountId) ?: return
      if (session.status != TradeStatus.LOCKED) {
        false
      } else {
        side.confirmed = true

        if (session.bothConfirmed) {
          session.status = TradeStatus.SETTLING
          true
        } else {
          false
        }
      }
    }

    if (readyToSettle) {
      settle(session)
    } else {
      pushState(session)
    }
  }

  /** Called off by one of the two players. */
  fun cancel(accountId: AccountId, tradeId: Long) {
    val session = sessions[tradeId] ?: return sendToHost(TradeCommand.Cancel(accountId, tradeId))

    val wasPending = synchronized(session) {
      if (session.sideOf(accountId) == null) return
      if (session.status == TradeStatus.SETTLING || session.status == TradeStatus.CLOSED) return

      val pending = session.status == TradeStatus.PENDING
      session.status = TradeStatus.CLOSED
      pending
    }

    // Backing out of a prompt is a decline, not a cancellation - the requester should hear the right thing.
    val reason = if (wasPending && accountId == session.target.accountId) {
      TradeEndReason.DECLINED
    } else {
      TradeEndReason.CANCELLED
    }

    finish(session, reason, byAccountId = accountId)
  }

  /**
   * Ends a trade from somewhere that must not block: the range sweep runs on the tick thread, and giving the
   * reservations back means a transaction plus two world scopes.
   */
  fun cancelAsync(tradeId: Long, reason: TradeEndReason) {
    val session = sessions[tradeId] ?: return

    synchronized(session) {
      if (session.status == TradeStatus.SETTLING || session.status == TradeStatus.CLOSED) return
      session.status = TradeStatus.CLOSED
    }

    asyncJobExecutor.submit(tradeId) { finish(session, reason, byAccountId = null) }
  }

  /** Kept on this node only, so it ends as it does for an account that went away. */
  @EventListener
  fun handleAccountLeftNode(event: AccountLeftNodeEvent) {
    handleAccountDisconnected(AccountDisconnectedEvent(this, event.accountId))
  }

  @EventListener
  @Order(AccountDisconnectedEvent.ListenerOrder.TRADE)
  fun handleAccountDisconnected(event: AccountDisconnectedEvent) {
    val tradeId = tradeByAccount[event.accountId] ?: return
    val session = sessions[tradeId]
    if (session == null) {
      // Hosted by another node: it ends the trade, and this node lets the account go.
      sendToHost(TradeCommand.Cancel(event.accountId, tradeId))
      tradeByAccount.remove(event.accountId, tradeId)
      return
    }

    synchronized(session) {
      if (session.status == TradeStatus.SETTLING || session.status == TradeStatus.CLOSED) return
      session.status = TradeStatus.CLOSED
    }

    finish(session, TradeEndReason.CANCELLED, byAccountId = event.accountId)
  }

  // ----------------------------------------------------------------- internals

  /**
   * Offered bestias leave their old owner's world first, then items and bestias change hands in one
   * transaction ([TradeSettlement]), then the bestias come into their new owner's world. A bestia that changed
   * since it was offered, or finds no room, fails the whole trade and goes back to its owner as it was.
   */
  private fun settle(session: TradeSession) {
    val requester = session.requester
    val target = session.target

    val offeredBestias = session.sides().flatMap { side -> side.offeredBestias.map { side.masterId to it } }
    val leaving = bestiaTransfer.leave(offeredBestias)
    if (leaving == null) {
      finish(session, TradeEndReason.FAILED, byAccountId = null)
      return
    }

    val result = try {
      tradeSettlement.settle(
        tradeId = session.tradeId,
        masterAId = requester.masterId,
        masterBId = target.masterId,
        expectedA = requester.offer.map { it.offerSlotId }.toSet(),
        expectedB = target.offer.map { it.offerSlotId }.toSet(),
        bestias = leaving.map { left ->
          val to = if (left.fromMasterId == requester.masterId) target else requester
          TradeSettlement.BestiaMove(left.offer.playerBestiaId, left.fromMasterId, to.masterId, left.vitals)
        },
        now = clock.instant(),
      )
    } catch (e: TradeSettlement.NoRoomException) {
      LOG.info { "Trade ${session.tradeId}: ${e.message}; nothing changed hands" }
      bestiaTransfer.comeBack(leaving)
      session.sides().forEach { deny(it.accountId, OpError.TRADE_BESTIA_NO_ROOM, e.masterName) }
      finish(session, TradeEndReason.CANCELLED, byAccountId = null, silent = true)
      return
    } catch (e: Exception) {
      LOG.error(e) { "Trade ${session.tradeId} could not be settled; nothing changed hands" }
      bestiaTransfer.comeBack(leaving)
      finish(session, TradeEndReason.FAILED, byAccountId = null)
      return
    }

    // Past the commit. Both offers left their live inventories when they were offered, so each side only has
    // to gain what the other gave. Somebody who went offline in between gets theirs from the database on their
    // next login - it is already durable.
    liveBags.grant(requester.entityId, result.items.toMasterA)
    liveBags.grant(target.entityId, result.items.toMasterB)

    if (result.arrivals.isNotEmpty()) {
      bestiaTransfer.arrive(result.arrivals) { masterId -> if (masterId == requester.masterId) requester.entityId else target.entityId }
      session.sides().forEach { ownedBestias.publish(it.accountId) }
    }

    synchronized(session) { session.status = TradeStatus.CLOSED }

    if (sessions.remove(session.tradeId) != null) {
      releaseHolds(session)
      pushFinalState(session, TradeStateSMSG.Status.COMPLETED)
    }

    metrics.tradeEnded("completed")
    LOG.debug { "Trade ${session.tradeId} settled between ${requester.masterId} and ${target.masterId}" }
  }

  /**
   * The one way a trade ends without an exchange: give every reservation back, take the markers off both
   * entities, tell whoever needs telling.
   *
   * The `sessions.remove` guard makes this idempotent, which it has to be - an expiry timer firing on an
   * already-answered request, and a disconnect racing a cancel, both arrive here.
   */
  private fun finish(session: TradeSession, reason: TradeEndReason, byAccountId: AccountId?, silent: Boolean = false) {
    if (sessions.remove(session.tradeId) == null) {
      return
    }

    session.sides().forEach { side ->
      val returned = inventoryService.releaseAllTradeReservations(side.masterId, session.tradeId)
      if (returned.isNotEmpty()) {
        liveBags.grant(side.entityId, returned)
      }
    }

    releaseHolds(session)
    pushFinalState(session, TradeStateSMSG.Status.CANCELLED)
    // Silent when the caller has already told both sides why.
    if (!silent) report(session, reason, byAccountId)
    metrics.tradeEnded(reason.name)

    LOG.debug { "Trade ${session.tradeId} ended: $reason" }
  }

  private fun releaseHolds(session: TradeSession) {
    session.sides().forEach { side ->
      tradeByAccount.remove(side.accountId, session.tradeId)
      world.modify(side.entityId) { id -> if (!isGhost(id)) remove(id, Trading::class) }
    }
    session.targetNode?.let { distant?.release(it, session.tradeId, session.target.accountId) }
  }

  /** Which of the `TRADE_*` codes each side hears, and whether they hear anything at all. */
  private fun report(session: TradeSession, reason: TradeEndReason, byAccountId: AccountId?) {
    when (reason) {
      TradeEndReason.EXPIRED ->
        deny(session.requester.accountId, OpError.TRADE_TARGET_UNAVAILABLE)

      TradeEndReason.DECLINED ->
        deny(session.requester.accountId, OpError.TRADE_DECLINED, session.target.masterName)

      // Whoever pressed Cancel does not need telling that they pressed Cancel.
      TradeEndReason.CANCELLED -> {
        val actor = byAccountId?.let { session.sideOf(it) }
        session.sides()
          .filter { it !== actor }
          .forEach { side -> deny(side.accountId, OpError.TRADE_CANCELLED, session.partnerOf(side).masterName) }
      }

      // Neither of them chose it, so both are told, and each is told about the other.
      TradeEndReason.WALKED_AWAY -> session.sides()
        .forEach { side -> deny(side.accountId, OpError.TRADE_WALKED_AWAY, session.partnerOf(side).masterName) }

      TradeEndReason.PARTNER_GONE -> session.sides()
        .forEach { side -> deny(side.accountId, OpError.TRADE_CANCELLED, session.partnerOf(side).masterName) }

      TradeEndReason.FAILED ->
        session.sides().forEach { deny(it.accountId, OpError.TRADE_FAILED) }
    }
  }

  /** Ends the requests nobody answered in time; the ending itself is a DB job, as a cancel's is. */
  @Scheduled(fixedDelay = 1_000)
  fun expireUnanswered() {
    val deadline = System.nanoTime() - TimeUnit.SECONDS.toNanos(REQUEST_TIMEOUT_SECONDS)

    for (session in sessions.values) {
      if (session.requestedAtNanos > deadline) continue

      val claimed = synchronized(session) {
        val pending = session.status == TradeStatus.PENDING
        if (pending) session.status = TradeStatus.CLOSED
        pending
      }
      if (!claimed) continue

      asyncJobExecutor.submit(session.tradeId) { finish(session, TradeEndReason.EXPIRED, byAccountId = null) }
    }
  }

  private fun sideFor(accountId: AccountId, entityId: EntityId): TradeSession.Side {
    val masterId = connectionInfoService.getMasterId(accountId)
    val master = masterRepository.findByIdOrThrow(masterId)

    return TradeSession.Side(
      accountId = accountId,
      masterId = masterId,
      entityId = entityId,
      masterName = master.name,
    )
  }

  /** Claims both accounts for [tradeId], or neither. */
  private fun claim(one: AccountId, other: AccountId, tradeId: Long): Boolean {
    if (tradeByAccount.putIfAbsent(one, tradeId) != null) {
      return false
    }

    if (tradeByAccount.putIfAbsent(other, tradeId) != null) {
      tradeByAccount.remove(one, tradeId)
      return false
    }

    return true
  }

  private fun release(one: AccountId, other: AccountId, tradeId: Long) {
    tradeByAccount.remove(one, tradeId)
    tradeByAccount.remove(other, tradeId)
  }

  private fun withinReach(one: EntityId, other: EntityId): Boolean = world.read {
    val onePos = get(one, Position::class)?.toVec3L() ?: return@read false
    val otherPos = get(other, Position::class)?.toVec3L() ?: return@read false

    onePos.distance(otherPos) <= MAX_TRADE_RANGE
  }

  private fun pushState(session: TradeSession) {
    session.sides().forEach { side -> outMessageProcessor.sendToPlayer(side.accountId, stateFor(session, side)) }
  }

  /**
   * Re-sends the truth to one side, which is how every refusal is answered.
   *
   * Silent unless a window is actually open: a message naming a trade that has not been accepted yet can only
   * come from a client that made it up, and answering it with a state would pop a trade window on somebody
   * who is still looking at the prompt.
   */
  private fun resendTo(session: TradeSession, accountId: AccountId) {
    val side = session.sideOf(accountId) ?: return

    val open = synchronized(session) {
      session.status == TradeStatus.OPEN || session.status == TradeStatus.LOCKED
    }
    if (!open) {
      return
    }

    outMessageProcessor.sendToPlayer(accountId, stateFor(session, side))
  }

  private fun pushFinalState(session: TradeSession, status: TradeStateSMSG.Status) {
    session.sides().forEach { side ->
      outMessageProcessor.sendToPlayer(side.accountId, stateFor(session, side, status))
    }
  }

  private fun stateFor(
    session: TradeSession,
    side: TradeSession.Side,
    forcedStatus: TradeStateSMSG.Status? = null,
  ): TradeStateSMSG = synchronized(session) {
    val partner = session.partnerOf(side)

    TradeStateSMSG(
      tradeId = session.tradeId,
      status = forcedStatus ?: if (session.status == TradeStatus.LOCKED) {
        TradeStateSMSG.Status.LOCKED
      } else {
        TradeStateSMSG.Status.OPEN
      },
      partnerMasterName = partner.masterName,
      partnerEntityId = partner.entityId,
      ownOffer = side.offer.toList(),
      partnerOffer = partner.offer.toList(),
      ownBestias = side.offeredBestias.toList(),
      partnerBestias = partner.offeredBestias.toList(),
      ownLocked = side.locked,
      partnerLocked = partner.locked,
      ownConfirmed = side.confirmed,
      partnerConfirmed = partner.confirmed,
    )
  }

  private fun deny(accountId: AccountId, code: OpError, vararg args: String) {
    outMessageProcessor.sendToPlayer(accountId, OperationErrorSMSG(code, args.toList()))
  }

  companion object {
    /**
     * How long an unanswered request stands. Shorter than a party invitation's minute because the two are
     * standing in front of each other: if it has not been answered in half a minute, it is not going to be.
     */
    const val REQUEST_TIMEOUT_SECONDS = 30L

    /**
     * How close the two have to be, in tiles - to start a trade and to keep one, which is why
     * [net.bestia.zone.trade.ecs.TradeRangeSystem] reads this one rather than declaring its own. Ten is far
     * enough to survive both parties shuffling about and close enough that a trade stays a face-to-face
     * gesture rather than a way to hand things across a town.
     *
     * `Vec3L.distance` is horizontal only and truncates, so this errs lenient and ignores height -
     * consistent with every other range check in the codebase.
     */
    const val MAX_TRADE_RANGE = 10L

    /**
     * Lines one side may offer. Every line is a reservation row and part of every state sent to both sides, so
     * the limit keeps both small; twelve fills the trade window.
     */
    const val MAX_OFFER_LINES = 12

    private val LOG = KotlinLogging.logger { }
  }
}
