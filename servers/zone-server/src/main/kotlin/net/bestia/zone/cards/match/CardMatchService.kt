package net.bestia.zone.cards.match

import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.session.AccountLeftNodeEvent
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.CardActionProto.CardAction
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.account.persistence.findByIdOrThrow
import net.bestia.zone.cards.CardDecks
import net.bestia.zone.cards.CardsConfig
import net.bestia.zone.cards.match.ecs.CardPlaying
import net.bestia.zone.ecs.core.EntityIdGenerator
import net.bestia.zone.ecs.core.SnowflakeEntityIdGenerator
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.entity.ecs.DeadActionGuard
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.session.AccountDisconnectedEvent
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import org.springframework.context.event.EventListener
import org.springframework.core.annotation.Order
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import java.security.SecureRandom
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.TextNode

/**
 * Card matches between two masters, from the challenge to the rating. The zone deals: the [CardTable] knows both
 * decks, and each master only gets the own view. Challenges and matches live in memory, like trades; only the rating
 * is stored.
 *
 * A match holds its monitor while it calls the table, and the table takes its own lock inside. Nothing here waits for
 * a world scope while it holds a match monitor.
 */
@Service
class CardMatchService(
  private val tables: CardTableLoader,
  private val decks: CardDecks,
  private val ratings: CardRatings,
  private val world: WorldView,
  private val connections: ConnectionInfoService,
  private val masters: MasterRepository,
  private val deadActionGuard: DeadActionGuard,
  private val out: OutMessageProcessor,
  private val config: CardsConfig,
  private val asyncJobs: AsyncJobExecutor,
  private val clock: Clock = Clock.systemUTC(),
  private val ids: EntityIdGenerator = SnowflakeEntityIdGenerator(),
  private val gameLog: GameLog = GameLog.SILENT,
) {

  private val matches = ConcurrentHashMap<Long, CardMatch>()

  /** Which match an account is tied up in, pending or running. One account, one table. */
  private val matchByAccount = ConcurrentHashMap<AccountId, Long>()

  private val random = SecureRandom()

  fun challenge(accountId: AccountId, targetEntityId: EntityId, deckId: Long) {
    if (tables.table == null) {
      deny(accountId, OpError.CARD_MATCHES_OFF)
      return
    }
    val challengerEntityId = activeMasterOf(accountId) ?: return
    if (world.read { deadActionGuard.refuses(this, challengerEntityId, "challenge to a card match") }) {
      return
    }

    val targetAccountId = world.read { get(targetEntityId, Account::class)?.accountId }
    if (targetAccountId == null || targetAccountId == accountId || activeMasterOf(targetAccountId) != targetEntityId) {
      deny(accountId, OpError.CARD_MATCH_TARGET_UNAVAILABLE)
      return
    }
    if (!withinReach(challengerEntityId, targetEntityId)) {
      deny(accountId, OpError.CARD_MATCH_OUT_OF_RANGE)
      return
    }
    val challengerMasterId = connections.getMasterId(accountId)
    if (decks.playable(challengerMasterId, deckId) == null) {
      deny(accountId, OpError.CARD_MATCH_DECK_NOT_PLAYABLE)
      return
    }

    // Read before the claim: a claim that a failed read leaves behind would keep both masters from playing.
    val challenger = sideOf(accountId, challengerEntityId, CardSeat.FIRST)
    val target = sideOf(targetAccountId, targetEntityId, CardSeat.SECOND)
    val matchId = ids.nextId()
    if (!claim(accountId, targetAccountId, matchId)) {
      deny(accountId, OpError.CARD_MATCH_TARGET_UNAVAILABLE)
      return
    }
    val match = CardMatch(matchId, challenger, target, challengerDeckId = deckId, challengedAtMs = clock.millis())
    matches[matchId] = match

    val rating = ratings.ratingOf(challengerMasterId)
    out.sendToPlayer(targetAccountId, CardMatchChallengeSMSG(matchId, challengerEntityId, match.challenger.name, rating))
    LOG.debug { "Card match $matchId: ${match.challenger.name} challenges ${match.target.name}" }
  }

  /** Only the challenged master may answer, and only once. A deck that cannot be played leaves the challenge open. */
  fun answer(accountId: AccountId, matchId: Long, accept: Boolean, deckId: Long) {
    val match = matches[matchId] ?: return
    if (synchronized(match) { match.status != CardMatch.Status.PENDING || accountId != match.target.accountId }) {
      return
    }
    if (!accept) {
      withdraw(match) { deny(match.challenger.accountId, OpError.CARD_MATCH_DECLINED, match.target.name) }
      return
    }

    val targetDeck = decks.playable(match.target.masterId, deckId)
    if (targetDeck == null) {
      deny(accountId, OpError.CARD_MATCH_DECK_NOT_PLAYABLE)
      return
    }
    // Ownership counts when the match starts: the challenger may have sold a card since the challenge.
    val challengerDeck = decks.playable(match.challenger.masterId, match.challengerDeckId)
    if (challengerDeck == null) {
      withdraw(match) {
        deny(match.challenger.accountId, OpError.CARD_MATCH_DECK_NOT_PLAYABLE)
        deny(match.target.accountId, OpError.CARD_MATCH_TARGET_UNAVAILABLE)
      }
      return
    }

    val tableSpot = tableSpotOf(match)
    if (tableSpot == null) {
      withdraw(match) { match.sides.forEach { deny(it.accountId, OpError.CARD_MATCH_TARGET_UNAVAILABLE) } }
      return
    }

    synchronized(match) {
      if (match.status != CardMatch.Status.PENDING) {
        return
      }
      table().open(match.id, listOf(challengerDeck, targetDeck), seed(), tableClock(), clock.millis())
      match.dealtDecks = mapOf(CardSeat.FIRST to challengerDeck, CardSeat.SECOND to targetDeck)
      match.status = CardMatch.Status.RUNNING
      sendViews(match)
    }
    match.sides.forEach { side -> world.modify(side.entityId) { id -> add(id, CardPlaying(match.id, tableSpot)) } }
    LOG.debug { "Card match $matchId: ${match.target.name} accepts" }
  }

  /** A refused action changes nothing; the actor gets the view again with the reason. */
  fun act(accountId: AccountId, matchId: Long, action: CardAction) {
    val match = matches[matchId] ?: return
    val ending = synchronized(match) {
      val side = match.sideOf(accountId)
      if (match.status != CardMatch.Status.RUNNING || side == null) {
        return
      }
      val engineAction = CardMatchWire.toEngine(action)
      val result = engineAction?.let { tryAct(match, side.seat, it) }
      if (result?.refusal != null || result == null) {
        sendView(match, side, result?.refusal ?: NO_ACTION)
        return
      }
      sendViews(match)
      endingOf(result.verdict, conceded = action.hasConcede())
    }
    ending?.let { finish(match, it) }
  }

  /** Ends the challenges nobody answered in time and the matches whose awaited master ran out of time. */
  @Scheduled(fixedDelay = 1_000)
  fun tick() {
    tick(clock.millis())
  }

  /** [nowMs] on the zone's clock. Public for tests, which cannot wait out a ten-minute bank. */
  fun tick(nowMs: Long) {
    val unansweredSince = nowMs - TimeUnit.SECONDS.toMillis(CHALLENGE_SECONDS)
    for (match in matches.values) {
      val pendingTooLong = synchronized(match) {
        match.status == CardMatch.Status.PENDING && match.challengedAtMs < unansweredSince
      }
      if (pendingTooLong) {
        withdraw(match) { deny(match.challenger.accountId, OpError.CARD_MATCH_EXPIRED, match.target.name) }
        continue
      }
      val ending = synchronized(match) {
        if (match.status != CardMatch.Status.RUNNING) null else endingOf(table().verdict(match.id, nowMs), conceded = false)
      }
      ending?.let { finish(match, it) }
    }
  }

  /** From the tick thread: the master behind [entityId] left the table, so the other one wins. */
  fun forfeitAsync(matchId: Long, entityId: EntityId, reason: CardMatchEndSMSG.Reason) {
    asyncJobs.submit(matchId) {
      val match = runningMatchOf(matchId, entityId) ?: return@submit
      val leaver = match.sides.firstOrNull { it.entityId == entityId } ?: return@submit
      finish(match, forfeit(match, leaver, reason))
    }
  }

  /** From the tick thread: the match ends without a result. */
  fun abortAsync(matchId: Long, entityId: EntityId, reason: CardMatchEndSMSG.Reason) {
    asyncJobs.submit(matchId) {
      val match = runningMatchOf(matchId, entityId) ?: return@submit
      finish(match, Ending(winner = null, rated = false, reason))
    }
  }

  /** Kept on this node only, so it ends as it does for an account that went away. */
  @EventListener
  fun handleAccountLeftNode(event: AccountLeftNodeEvent) {
    handleAccountDisconnected(AccountDisconnectedEvent(this, event.accountId))
  }

  @EventListener
  @Order(AccountDisconnectedEvent.ListenerOrder.CARD_MATCH)
  fun handleAccountDisconnected(event: AccountDisconnectedEvent) {
    val match = matchByAccount[event.accountId]?.let { matches[it] } ?: return
    val leaver = match.sideOf(event.accountId) ?: return
    if (synchronized(match) { match.status == CardMatch.Status.PENDING }) {
      withdraw(match) {
        if (leaver == match.target) {
          deny(match.challenger.accountId, OpError.CARD_MATCH_TARGET_UNAVAILABLE)
        }
      }
      return
    }
    finish(match, forfeit(match, leaver, CardMatchEndSMSG.Reason.DISCONNECTED))
  }

  /** The winner is null for a draw; an unrated ending changes no rating. */
  data class Ending(val winner: CardSeat?, val rated: Boolean, val reason: CardMatchEndSMSG.Reason)

  /** Ends a running match. The first ending wins; later ones find the match over. */
  fun finish(match: CardMatch, played: Ending) {
    synchronized(match) {
      if (match.status != CardMatch.Status.RUNNING) {
        return
      }
      match.status = CardMatch.Status.ENDED
      table().close(match.id)
    }
    release(match)
    val ending = withOwnershipChecked(match, played)
    match.sides.forEach { side -> world.modify(side.entityId) { id -> remove(id, CardPlaying::class) } }

    val winnerId = ending.winner?.let { match.sideAt(it).masterId }
    val standings = if (ending.rated) {
      val (first, second) = ratings.record(match.challenger.masterId, match.target.masterId, winnerId)
      listOf(first, second)
    } else {
      match.sides.map { ratings.standing(it.masterId) }
    }
    match.sides.zip(standings).forEach { (side, standing) ->
      out.sendToPlayer(side.accountId, CardMatchEndSMSG(match.id, resultOf(side, ending), ending.reason, standing))
    }
    if (ending.rated && winnerId != null) {
      val loserId = match.sides.first { it.masterId != winnerId }.masterId
      gameLog.record(GameEvent(GameEventKind.CARD_MATCH_WON, winnerId, otherMasterId = loserId))
    }
    LOG.debug { "Card match ${match.id} ended: $ending" }
  }

  /**
   * A master who sold or gave away a card of the dealt deck during the match loses it. The cards are not locked while
   * the match runs, so this is the only check after the start. An aborted match has no result to lose.
   */
  private fun withOwnershipChecked(match: CardMatch, played: Ending): Ending {
    if (!played.rated) {
      return played
    }
    val notOwning = match.sides.filterNot { decks.ownsAll(it.masterId, match.dealtDecks.getValue(it.seat)) }
    return when (notOwning.size) {
      0 -> played
      1 -> forfeit(match, notOwning.single(), CardMatchEndSMSG.Reason.CARDS_NOT_OWNED)
      else -> Ending(winner = null, rated = false, CardMatchEndSMSG.Reason.CARDS_NOT_OWNED)
    }
  }

  private fun forfeit(match: CardMatch, leaver: CardMatch.Side, reason: CardMatchEndSMSG.Reason): Ending {
    val stayer = match.sides.single { it != leaver }
    return Ending(stayer.seat, rated = true, reason)
  }

  /**
   * The match a guard found, or null if it is over. A marker outlives its match when the match ends while the marker
   * is being set. The guard would find that marker forever, so this removes it.
   */
  private fun runningMatchOf(matchId: Long, entityId: EntityId): CardMatch? {
    val match = matches[matchId]
    if (match == null) {
      world.modify(entityId) { id ->
        if (get(id, CardPlaying::class)?.matchId == matchId) {
          remove(id, CardPlaying::class)
        }
      }
    }
    return match
  }

  /** Halfway between the two masters: each must stay near it. */
  private fun tableSpotOf(match: CardMatch): Vec3L? {
    return world.read {
      val challenger = get(match.challenger.entityId, Position::class)?.toVec3L() ?: return@read null
      val target = get(match.target.entityId, Position::class)?.toVec3L() ?: return@read null
      (challenger + target) * 0.5f
    }
  }

  private fun tryAct(match: CardMatch, seat: CardSeat, action: JsonNode): CardTable.ActResult? {
    return try {
      table().act(match.id, seat, action, clock.millis())
    } catch (e: CardTable.Failure) {
      // An action the engine cannot even read: a broken client, not a reason to end the match.
      LOG.warn { "Card match ${match.id}: unreadable action from seat $seat: ${e.message}" }
      null
    }
  }

  private fun endingOf(verdict: CardVerdict, conceded: Boolean): Ending? {
    return when (verdict) {
      is CardVerdict.Running -> null
      CardVerdict.Draw -> Ending(winner = null, rated = true, CardMatchEndSMSG.Reason.PLAYED_OUT)
      is CardVerdict.Won -> {
        val reason = when {
          conceded -> CardMatchEndSMSG.Reason.CONCEDED
          verdict.byTimeout -> CardMatchEndSMSG.Reason.TIMEOUT
          else -> CardMatchEndSMSG.Reason.PLAYED_OUT
        }
        Ending(verdict.winner, rated = true, reason)
      }
    }
  }

  private fun resultOf(side: CardMatch.Side, ending: Ending): CardMatchEndSMSG.Result {
    return when {
      !ending.rated -> CardMatchEndSMSG.Result.ABORTED
      ending.winner == null -> CardMatchEndSMSG.Result.DRAW
      ending.winner == side.seat -> CardMatchEndSMSG.Result.WON
      else -> CardMatchEndSMSG.Result.LOST
    }
  }

  /** Ends a challenge that never became a match. */
  private fun withdraw(match: CardMatch, tell: () -> Unit) {
    val withdrawn = synchronized(match) {
      val pending = match.status == CardMatch.Status.PENDING
      if (pending) {
        match.status = CardMatch.Status.ENDED
      }
      pending
    }
    if (withdrawn) {
      release(match)
      tell()
    }
  }

  private fun sendViews(match: CardMatch) {
    match.sides.forEach { sendView(match, it, refusal = null) }
  }

  /** Each view holds the moves since that master's last view, so every move must be followed by a view to both. */
  private fun sendView(match: CardMatch, side: CardMatch.Side, refusal: JsonNode?) {
    val view = table().view(match.id, side.seat, clock.millis())
    out.sendToPlayer(side.accountId, CardMatchViewSMSG(CardMatchWire.view(match.id, view, match.names, refusal)))
  }

  private fun activeMasterOf(accountId: AccountId): EntityId? {
    val entityId = try {
      connections.getActiveEntityId(accountId)
    } catch (_: Exception) {
      return null
    }
    return entityId.takeIf { world.read { has(it, Master::class) } }
  }

  private fun sideOf(accountId: AccountId, entityId: EntityId, seat: CardSeat): CardMatch.Side {
    val masterId = connections.getMasterId(accountId)
    return CardMatch.Side(accountId, masterId, entityId, masters.findByIdOrThrow(masterId).name, seat)
  }

  private fun withinReach(one: EntityId, other: EntityId): Boolean {
    return world.read {
      val onePosition = get(one, Position::class)?.toVec3L() ?: return@read false
      val otherPosition = get(other, Position::class)?.toVec3L() ?: return@read false
      onePosition.distance(otherPosition) <= MAX_RANGE
    }
  }

  /** Claims both accounts for [matchId], or neither. */
  private fun claim(one: AccountId, other: AccountId, matchId: Long): Boolean {
    if (matchByAccount.putIfAbsent(one, matchId) != null) {
      return false
    }
    if (matchByAccount.putIfAbsent(other, matchId) != null) {
      matchByAccount.remove(one, matchId)
      return false
    }
    return true
  }

  private fun release(match: CardMatch) {
    matches.remove(match.id)
    match.sides.forEach { matchByAccount.remove(it.accountId, match.id) }
  }

  private fun table(): CardTable {
    return checkNotNull(tables.table) { "card matches are off" }
  }

  private fun tableClock(): CardTable.Clock {
    return CardTable.Clock(
      bankMs = TimeUnit.MINUTES.toMillis(config.match.bankMinutes),
      incrementMs = TimeUnit.SECONDS.toMillis(config.match.incrementSeconds),
    )
  }

  /** Whoever knows the seed knows the order of both decks. */
  private fun seed(): ByteArray {
    return ByteArray(SEED_BYTES).also(random::nextBytes)
  }

  private fun deny(accountId: AccountId, code: OpError, vararg args: String) {
    out.sendToPlayer(accountId, OperationErrorSMSG(code, args.toList()))
  }

  companion object {
    /** In tiles, as for a trade: a card match is played face to face. */
    const val MAX_RANGE = 10L
    const val CHALLENGE_SECONDS = 30L
    private const val SEED_BYTES = 32
    private val NO_ACTION = TextNode("no_action")
    private val LOG = KotlinLogging.logger { }
  }
}
