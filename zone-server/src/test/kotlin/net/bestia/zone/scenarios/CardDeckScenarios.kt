package net.bestia.zone.scenarios

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.account.AccountFactory
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.cards.CardAlbums
import net.bestia.zone.cards.CardDecks
import net.bestia.zone.cards.CardDecksSMSG
import net.bestia.zone.cards.match.CardTableLoader
import net.bestia.zone.cards.match.DeckProblem
import net.bestia.zone.cards.net.DeleteCardDeckCMSG
import net.bestia.zone.cards.net.GetCardDecksCMSG
import net.bestia.zone.cards.net.PutCardsInAlbumCMSG
import net.bestia.zone.cards.net.SaveCardDeckCMSG
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.master.MasterFactory
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.mocks.GameClientMock
import net.bestia.zone.mocks.GameClientMockFactory
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.world.MasterSpawnPointService
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.awt.Color
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * One master builds decks from four Blob cards, two of them in an album, and sixty Ember Vents: a draft, a deck that
 * names more copies than the master owns, and a deck that can be played. A master keeps ten decks at most.
 */
class CardDeckScenarios : BestiaNoSocketScenario(autoClientConnect = false) {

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
  private lateinit var tableLoader: CardTableLoader

  @Autowired
  private lateinit var world: WorldView

  private lateinit var client: GameClientMock

  @BeforeAll
  fun createDeckBuilder() {
    val account = accountFactory.createAccount(LOGIN_ACCOUNT_ID)
    val masterId = masterFactory.create(
      account.id,
      MasterFactory.CreateMasterData(
        name = "deckbuilder",
        hairColor = Color.BLUE,
        skinColor = Color.BLUE,
        hair = Hairstyle.HAIR_1,
        face = Face.FACE_1,
        body = BodyType.BODY_M_1,
        spawnPointId = masterSpawnPointService.ensureComputed().first().id.toInt(),
        slot = 0,
      )
    ).id
    inventoryService.grantToMaster(masterId, CardAlbums.ITEM_ID, 1)
    inventoryService.grantToMaster(masterId, BLOB_CARD, 4)
    inventoryService.grantToMaster(masterId, EMBER_VENT_CARD, 60)

    client = gameClientFactory.getGameClient(accountId = account.id)
    client.connect(masterId)
    await { assertEquals(4, bag().count { it.itemId == BLOB_CARD }) }
    val albumId = bag().single { it.itemId == CardAlbums.ITEM_ID }.playerItemId
    val blobs = bag().filter { it.itemId == BLOB_CARD }.map { it.playerItemId }
    client.sendMessage(PutCardsInAlbumCMSG(client.connectedPlayerId, albumId, blobs.take(2)))
    await { assertEquals(2, bag().count { it.itemId == BLOB_CARD }) }
  }

  @AfterAll
  fun leaveNothingBehind() {
    client.disconnect()
  }

  @Test
  @Order(1)
  fun `a master without decks sees the cards in the bag and in the album`() {
    client.sendMessage(GetCardDecksCMSG(client.connectedPlayerId))

    await {
      val decks = client.getLastReceived(CardDecksSMSG::class)
      assertEquals(emptyList(), decks.decks)
      assertEquals(mapOf(BLOB to 4, EMBER_VENT to 60), decks.owned)
      assertEquals(CardDecks.MAX_DECKS, decks.maxDecks)
    }
  }

  @Test
  @Order(2)
  fun `a draft is saved but cannot be played, and a deck of more copies than owned is not owned`() {
    client.sendMessage(SaveCardDeckCMSG(client.connectedPlayerId, null, " Blobs ", mapOf(BLOB to 4)))
    await { assertEquals(1, client.getLastReceived(CardDecksSMSG::class).decks.size) }
    val draft = client.getLastReceived(CardDecksSMSG::class).decks.single()

    assertEquals("Blobs", draft.name)
    assertTrue(draft.owned)
    assertFalse(draft.legal)
    if (tableLoader.table != null) {
      assertEquals(listOf(DeckProblem.TooFewCards(cards = 4, min = 60)), draft.problems)
    }

    client.sendMessage(SaveCardDeckCMSG(client.connectedPlayerId, draft.id, "Blobs", mapOf(BLOB to 5)))
    await {
      val changed = client.getLastReceived(CardDecksSMSG::class).decks.single()
      assertEquals(draft.id, changed.id)
      assertFalse(changed.owned)
    }
  }

  @Test
  @Order(3)
  fun `sixty owned Ember Vents can be played`() {
    client.sendMessage(SaveCardDeckCMSG(client.connectedPlayerId, null, "Vents", mapOf(EMBER_VENT to 60)))

    await {
      val vents = client.getLastReceived(CardDecksSMSG::class).decks.single { it.name == "Vents" }
      assertTrue(vents.owned)
      assertEquals(tableLoader.table != null, vents.legal)
    }
  }

  @Test
  @Order(4)
  fun `a card that is not a card item is refused`() {
    client.sendMessage(SaveCardDeckCMSG(client.connectedPlayerId, null, "Apples", mapOf(9_999 to 1)))

    await { assertTrue(client.receivedAny(OperationErrorSMSG::class) { it.code == OpError.REQUEST_REFUSED }) }
  }

  @Test
  @Order(5)
  fun `an eleventh deck is refused and a deleted one makes room`() {
    repeat(CardDecks.MAX_DECKS - 2) { n ->
      client.sendMessage(SaveCardDeckCMSG(client.connectedPlayerId, null, "Deck $n", mapOf(BLOB to 1)))
    }
    await { assertEquals(CardDecks.MAX_DECKS, client.getLastReceived(CardDecksSMSG::class).decks.size) }

    client.sendMessage(SaveCardDeckCMSG(client.connectedPlayerId, null, "One too many", mapOf(BLOB to 1)))
    await {
      assertTrue(client.receivedAny(OperationErrorSMSG::class) {
        it.code == OpError.CARD_DECK_LIMIT && it.args == listOf("${CardDecks.MAX_DECKS}")
      })
    }

    val first = client.getLastReceived(CardDecksSMSG::class).decks.first()
    client.sendMessage(DeleteCardDeckCMSG(client.connectedPlayerId, first.id))
    await {
      val left = client.getLastReceived(CardDecksSMSG::class).decks
      assertEquals(CardDecks.MAX_DECKS - 1, left.size)
      assertTrue(left.none { it.id == first.id })
    }
  }

  private fun bag(): List<Inventory.Item> {
    val masterEntityId = connectionInfoService.getSelectedMasterEntityId(client.connectedPlayerId)

    return world.read { get(masterEntityId, Inventory::class)?.getItems().orEmpty() }
  }

  private companion object {
    const val LOGIN_ACCOUNT_ID = 65L
    const val BLOB_CARD = 840L
    const val EMBER_VENT_CARD = 962L
    const val BLOB = 305
    const val EMBER_VENT = 1
  }
}
