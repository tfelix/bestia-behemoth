package net.bestia.zone.scenarios

import net.bestia.protocol.CardActionProto.CardAction
import net.bestia.protocol.CardMatchViewSmsgProto.CardMatchViewSMSG
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.account.AccountFactory
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.battle.ecs.status.InCombat
import net.bestia.zone.cards.CardDecksSMSG
import net.bestia.zone.cards.match.CardAutopilot
import net.bestia.zone.cards.match.CardMatchChallengeSMSG
import net.bestia.zone.cards.match.CardMatchEndSMSG
import net.bestia.zone.cards.match.CardMatchService
import net.bestia.zone.cards.match.CardMatchViewSMSG as ViewMessage
import net.bestia.zone.cards.match.CardMatchWire
import net.bestia.zone.cards.match.CardRatings
import net.bestia.zone.cards.match.CardSeat
import net.bestia.zone.cards.match.CardTableLoader
import net.bestia.zone.cards.net.AnswerCardMatchCMSG
import net.bestia.zone.cards.net.CardMatchActionCMSG
import net.bestia.zone.cards.net.ChallengeCardMatchCMSG
import net.bestia.zone.cards.net.GetCardDecksCMSG
import net.bestia.zone.cards.net.SaveCardDeckCMSG
import net.bestia.zone.cards.pack.CardPacks
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.master.MasterFactory
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.mocks.GameClientMock
import net.bestia.zone.mocks.GameClientMockFactory
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.world.MasterSpawnPointService
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.awt.Color
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Two masters with the Fire and the Water starter deck challenge each other, side by side at the spawn point. Needs
 * the card table module, like `CardTableTest`.
 */
class CardMatchScenarios : BestiaNoSocketScenario(autoClientConnect = false) {

  @Autowired
  private lateinit var accountFactory: AccountFactory

  @Autowired
  private lateinit var masterFactory: MasterFactory

  @Autowired
  private lateinit var masterSpawnPointService: MasterSpawnPointService

  @Autowired
  private lateinit var inventoryService: InventoryService

  @Autowired
  private lateinit var gameClientFactory: GameClientMockFactory

  @Autowired
  private lateinit var connectionInfoService: ConnectionInfoService

  @Autowired
  private lateinit var cardPacks: CardPacks

  @Autowired
  private lateinit var tableLoader: CardTableLoader

  @Autowired
  private lateinit var matches: CardMatchService

  @Autowired
  private lateinit var ratings: CardRatings

  @Autowired
  private lateinit var world: WorldView

  private lateinit var anna: Player
  private lateinit var bert: Player

  /** [deckId] is the starter deck; [draftId] a deck the master does not own. */
  private class Player(val client: GameClientMock, val masterId: Long, val deckId: Long, val draftId: Long) {
    val accountId: Long
      get() {
        return client.connectedPlayerId
      }
  }

  @BeforeAll
  fun seatTwoMasters() {
    if (tableLoader.table == null) {
      return
    }
    anna = createPlayer(ANNA_ACCOUNT_ID, "cardanna", FIRE_STARTER)
    bert = createPlayer(BERT_ACCOUNT_ID, "cardbert", WATER_STARTER)
    standBesideAnna(bert)
  }

  @AfterAll
  fun leaveNothingBehind() {
    if (tableLoader.table != null) {
      anna.client.disconnect()
      bert.client.disconnect()
    }
  }

  @BeforeEach
  fun needsTheModule() {
    assumeTrue(tableLoader.table != null || System.getenv("CI") != null, "run bestiarium/crates/table/build.sh first")
  }

  @Test
  fun `a deck the master does not own cannot challenge`() {
    anna.client.sendMessage(ChallengeCardMatchCMSG(anna.accountId, entityOf(bert), anna.draftId))

    await { assertEquals(OpError.CARD_MATCH_DECK_NOT_PLAYABLE, anna.client.getLastReceived(OperationErrorSMSG::class).code) }
  }

  @Test
  fun `the challenged master sees who challenges, and a decline names who declined`() {
    val challenge = challenge(anna, bert)
    assertEquals("cardanna", challenge.challengerName)
    assertEquals(entityOf(anna), challenge.challengerEntityId)
    assertEquals(ratings.ratingOf(anna.masterId), challenge.challengerRating)

    bert.client.sendMessage(AnswerCardMatchCMSG(bert.accountId, challenge.matchId, accept = false, deckId = 0))

    val declined = awaitError(anna, OpError.CARD_MATCH_DECLINED)
    assertEquals(listOf("cardbert"), declined.args)
  }

  @Test
  fun `an unanswered challenge expires after half a minute`() {
    challenge(anna, bert)

    matches.tick(System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(CardMatchService.CHALLENGE_SECONDS + 1))

    assertEquals(listOf("cardbert"), awaitError(anna, OpError.CARD_MATCH_EXPIRED).args)
  }

  @Test
  fun `a whole match plays to its end through the wire and rates both masters`() {
    val before = mapOf(anna to ratings.standing(anna.masterId), bert to ratings.standing(bert.masterId))
    val matchId = startMatch()

    val seen = mutableMapOf(anna to 0, bert to 0)
    var actions = 0
    while (endOf(anna) == null && actions < MAX_ACTIONS) {
      val (player, view) = nextToAct(seen)
      seen[player] = viewsOf(player)
      val action = if (view.refusal.isEmpty()) CardAutopilot.next(view) else CardAutopilot.PASS
      player.client.sendMessage(CardMatchActionCMSG(player.accountId, matchId, action))
      actions++
    }

    val ends = awaitEnds()
    assertEquals(CardMatchEndSMSG.Reason.PLAYED_OUT, ends.getValue(anna).reason)
    val (winner, loser) = if (ends.getValue(anna).result == CardMatchEndSMSG.Result.WON) anna to bert else bert to anna
    assertEquals(CardMatchEndSMSG.Result.LOST, ends.getValue(loser).result)
    assertEquals(before.getValue(winner).wins + 1, ratings.standing(winner.masterId).wins)
    assertEquals(before.getValue(loser).losses + 1, ratings.standing(loser.masterId).losses)
    assertTrue(ends.getValue(winner).standing.after > before.getValue(winner).after)

    // The deck window shows the record from the decks answer.
    winner.client.sendMessage(GetCardDecksCMSG(winner.accountId))
    assertEquals(ratings.standing(winner.masterId), winner.client.getLastReceived(CardDecksSMSG::class).standing)
  }

  @Test
  fun `a master who concedes out of turn loses at once`() {
    val matchId = startMatch()
    val waiting = if (awaitedSeatOf(anna) == CardSeat.FIRST) bert else anna

    waiting.client.sendMessage(CardMatchActionCMSG(waiting.accountId, matchId, CONCEDE))

    val ends = awaitEnds()
    assertEquals(CardMatchEndSMSG.Reason.CONCEDED, ends.getValue(waiting).reason)
    assertEquals(CardMatchEndSMSG.Result.LOST, ends.getValue(waiting).result)
  }

  @Test
  fun `a master who runs out of time loses`() {
    startMatch()
    val awaited = if (awaitedSeatOf(anna) == CardSeat.FIRST) anna else bert

    matches.tick(System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(BANK_MINUTES + 1))

    val ends = awaitEnds()
    assertEquals(CardMatchEndSMSG.Reason.TIMEOUT, ends.getValue(awaited).reason)
    assertEquals(CardMatchEndSMSG.Result.LOST, ends.getValue(awaited).result)
  }

  @Test
  fun `a master who walks away from the table loses`() {
    startMatch()
    val home = world.read { get(entityOf(bert), Position::class)!!.toVec3L() }

    world.modify(entityOf(bert)) { id -> get(id, Position::class)!!.x = home.x + 50 }
    try {
      val ends = awaitEnds()
      assertEquals(CardMatchEndSMSG.Reason.WALKED_AWAY, ends.getValue(bert).reason)
      assertEquals(CardMatchEndSMSG.Result.LOST, ends.getValue(bert).result)
    } finally {
      world.modify(entityOf(bert)) { id -> get(id, Position::class)!!.x = home.x }
    }
  }

  @Test
  fun `an attack on a master at the table ends the match without a result`() {
    startMatch()
    val before = ratings.standing(anna.masterId)

    world.modify(entityOf(anna)) { id -> add(id, InCombat()) }
    try {
      val ends = awaitEnds()
      assertEquals(CardMatchEndSMSG.Reason.ATTACKED, ends.getValue(bert).reason)
      assertEquals(CardMatchEndSMSG.Result.ABORTED, ends.getValue(anna).result)
      assertEquals(before, ratings.standing(anna.masterId))
    } finally {
      world.modify(entityOf(anna)) { id -> remove(id, InCombat::class) }
    }
  }

  @Test
  fun `a master who disconnects loses`() {
    startMatch()

    bert.client.disconnect()
    try {
      await {
        val end = assertNotNull(endOf(anna))
        assertEquals(CardMatchEndSMSG.Reason.DISCONNECTED, end.reason)
        assertEquals(CardMatchEndSMSG.Result.WON, end.result)
      }
    } finally {
      bert.client.connect(bert.masterId)
      await { standBesideAnna(bert) }
    }
  }

  @Test
  fun `a master who gave away a card of the deck loses when the match ends`() {
    val matchId = startMatch()
    val waiting = if (awaitedSeatOf(anna) == CardSeat.FIRST) bert else anna

    withoutOneCard(anna, FIRE_STARTER) {
      waiting.client.sendMessage(CardMatchActionCMSG(waiting.accountId, matchId, CONCEDE))

      val ends = awaitEnds()
      assertEquals(CardMatchEndSMSG.Reason.CARDS_NOT_OWNED, ends.getValue(anna).reason)
      assertEquals(CardMatchEndSMSG.Result.LOST, ends.getValue(anna).result)
      assertEquals(CardMatchEndSMSG.Result.WON, ends.getValue(bert).result)
    }
  }

  @Test
  fun `a match ends without a result when neither master still owns the deck`() {
    val matchId = startMatch()
    val before = ratings.standing(anna.masterId)

    withoutOneCard(anna, FIRE_STARTER) {
      withoutOneCard(bert, WATER_STARTER) {
        anna.client.sendMessage(CardMatchActionCMSG(anna.accountId, matchId, CONCEDE))

        val ends = awaitEnds()
        assertEquals(CardMatchEndSMSG.Reason.CARDS_NOT_OWNED, ends.getValue(bert).reason)
        assertEquals(CardMatchEndSMSG.Result.ABORTED, ends.getValue(anna).result)
        assertEquals(before, ratings.standing(anna.masterId))
      }
    }
  }

  /** The other tests play the same starter decks, so the card comes back afterwards. */
  private fun withoutOneCard(player: Player, starterItemId: Long, during: () -> Unit) {
    val card = assertNotNull(cardPacks.starterOf(starterItemId)).cards.keys.first()
    val itemId = assertNotNull(cardPacks.itemIdOf(card))
    assertNotNull(inventoryService.removeOneFromMaster(player.masterId, itemId, 1))
    try {
      during()
    } finally {
      inventoryService.grantToMaster(player.masterId, itemId, 1)
    }
  }

  private fun createPlayer(accountId: Long, name: String, starterItemId: Long): Player {
    val account = accountFactory.createAccount(accountId)
    val masterId = masterFactory.create(
      account.id,
      MasterFactory.CreateMasterData(
        name = name,
        hairColor = Color.BLUE,
        skinColor = Color.BLUE,
        hair = Hairstyle.HAIR_1,
        face = Face.FACE_1,
        body = BodyType.BODY_M_1,
        spawnPointId = masterSpawnPointService.ensureComputed().first().id.toInt(),
        slot = 0,
      )
    ).id
    val starter = assertNotNull(cardPacks.starterOf(starterItemId))
    starter.cards.forEach { (card, copies) ->
      inventoryService.grantToMaster(masterId, assertNotNull(cardPacks.itemIdOf(card)), copies)
    }

    val client = gameClientFactory.getGameClient(accountId = account.id)
    client.connect(masterId)
    await { assertNotNull(connectionInfoService.getSelectedMasterEntityId(account.id)) }
    val deckId = saveDeck(client, starter.deckName, starter.cards)
    val draftId = saveDeck(client, "Too many", starter.cards.mapValues { (_, copies) -> copies + 1 })
    return Player(client, masterId, deckId, draftId)
  }

  /** Masters spawn spread around the spawn point, and a challenge needs them face to face. */
  private fun standBesideAnna(player: Player) {
    val spot = world.read { get(entityOf(anna), Position::class)!!.toVec3L() }
    world.modify(entityOf(player)) { id ->
      val position = get(id, Position::class)!!
      position.x = spot.x
      position.y = spot.y
      position.z = spot.z
    }
  }

  private fun saveDeck(client: GameClientMock, name: String, cards: Map<Int, Int>): Long {
    client.sendMessage(SaveCardDeckCMSG(client.connectedPlayerId, null, name, cards))
    var deckId = 0L
    await { deckId = client.getLastReceived(CardDecksSMSG::class).decks.single { it.name == name }.id }
    return deckId
  }

  private fun entityOf(player: Player): Long {
    return connectionInfoService.getSelectedMasterEntityId(player.accountId)!!
  }

  private fun challenge(from: Player, to: Player): CardMatchChallengeSMSG {
    val before = to.client.countReceived(CardMatchChallengeSMSG::class) { true }
    from.client.sendMessage(ChallengeCardMatchCMSG(from.accountId, entityOf(to), from.deckId))
    await { assertEquals(before + 1, to.client.countReceived(CardMatchChallengeSMSG::class) { true }) }
    return to.client.getLastReceived(CardMatchChallengeSMSG::class)
  }

  /** Anna challenges, Bert accepts; both get the first view. Clears both inboxes first. */
  private fun startMatch(): Long {
    anna.client.clearMessages()
    bert.client.clearMessages()
    val challenge = challenge(anna, bert)
    bert.client.sendMessage(AnswerCardMatchCMSG(bert.accountId, challenge.matchId, accept = true, deckId = bert.deckId))
    await {
      assertTrue(viewsOf(anna) > 0)
      assertTrue(viewsOf(bert) > 0)
    }
    return challenge.matchId
  }

  private fun awaitedSeatOf(player: Player): CardSeat {
    val awaiting = lastView(player).awaiting.seat
    return if (awaiting == CardMatchWire.wireSeat(CardSeat.FIRST)) CardSeat.FIRST else CardSeat.SECOND
  }

  /** The master the match waits for, with a view newer than that master's last move. */
  private fun nextToAct(seen: Map<Player, Int>): Pair<Player, CardMatchViewSMSG> {
    fun ready(): Pair<Player, CardMatchViewSMSG>? {
      return listOf(anna, bert).firstNotNullOfOrNull { player ->
        val view = lastView(player)
        (player to view).takeIf { viewsOf(player) > seen.getValue(player) && view.awaiting.seat == view.seat }
      }
    }
    // A handler sends both views before the action returns, so waiting is the exception.
    ready()?.let { return it }
    var next: Pair<Player, CardMatchViewSMSG>? = null
    await { next = assertNotNull(ready()) }
    return next!!
  }

  private fun lastView(player: Player): CardMatchViewSMSG {
    return player.client.getLastReceived(ViewMessage::class).view
  }

  private fun viewsOf(player: Player): Int {
    return player.client.countReceived(ViewMessage::class) { true }
  }

  private fun endOf(player: Player): CardMatchEndSMSG? {
    return player.client.tryGetLastReceived(CardMatchEndSMSG::class)
  }

  private fun awaitEnds(): Map<Player, CardMatchEndSMSG> {
    await {
      assertNotNull(endOf(anna))
      assertNotNull(endOf(bert))
    }
    return mapOf(anna to endOf(anna)!!, bert to endOf(bert)!!)
  }

  private fun awaitError(player: Player, code: OpError): OperationErrorSMSG {
    var error: OperationErrorSMSG? = null
    await {
      error = player.client.getLastReceived(OperationErrorSMSG::class)
      assertEquals(code, error!!.code)
    }
    return error!!
  }

  private companion object {
    const val ANNA_ACCOUNT_ID = 67L
    const val BERT_ACCOUNT_ID = 68L
    const val FIRE_STARTER = 951L
    const val WATER_STARTER = 957L
    const val BANK_MINUTES = 10L
    const val MAX_ACTIONS = 3_000
    val CONCEDE: CardAction = CardAction.newBuilder().setConcede(CardAction.Concede.getDefaultInstance()).build()
  }
}
