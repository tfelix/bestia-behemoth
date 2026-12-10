package net.bestia.zone.scenarios

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.account.AccountFactory
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.cards.CardAlbums
import net.bestia.zone.cards.CardAlbumSMSG
import net.bestia.zone.cards.net.OpenCardAlbumCMSG
import net.bestia.zone.cards.net.PutCardsInAlbumCMSG
import net.bestia.zone.cards.net.TakeCardsFromAlbumCMSG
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
import kotlin.test.assertTrue

/** One master sorts two cards into an album and one back out, and cannot put an apple in. */
class CardAlbumScenarios : BestiaNoSocketScenario(autoClientConnect = false) {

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
  private lateinit var world: WorldView

  private lateinit var client: GameClientMock

  private var albumId = 0L
  private var cardIds = emptyList<Long>()

  @BeforeAll
  fun createCollector() {
    val account = accountFactory.createAccount(LOGIN_ACCOUNT_ID)
    val masterId = masterFactory.create(
      account.id,
      MasterFactory.CreateMasterData(
        name = "collector",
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
    inventoryService.grantToMaster(masterId, BLOB_CARD, 2)
    inventoryService.grantToMaster(masterId, APPLE, 1)

    client = gameClientFactory.getGameClient(accountId = account.id)
    client.connect(masterId)
    await {
      albumId = bag().single { it.itemId == CardAlbums.ITEM_ID }.playerItemId
      cardIds = bag().filter { it.itemId == BLOB_CARD }.map { it.playerItemId }
      assertEquals(2, cardIds.size)
    }
  }

  @AfterAll
  fun leaveNothingBehind() {
    client.disconnect()
  }

  @Test
  @Order(1)
  fun `cards put into the album leave the bag`() {
    client.sendMessage(PutCardsInAlbumCMSG(client.connectedPlayerId, albumId, cardIds))

    await {
      val album = client.getLastReceived(CardAlbumSMSG::class)
      assertEquals(cardIds.toSet(), album.cards.map { it.uniqueId }.toSet())
      assertTrue(bag().none { it.itemId == BLOB_CARD })
    }
  }

  @Test
  @Order(2)
  fun `an apple does not fit in a card album`() {
    val apple = bag().single { it.itemId == APPLE }.playerItemId

    client.sendMessage(PutCardsInAlbumCMSG(client.connectedPlayerId, albumId, listOf(apple)))

    await { assertTrue(client.receivedAny(OperationErrorSMSG::class) { it.code == OpError.REQUEST_REFUSED }) }
    assertTrue(bag().any { it.itemId == APPLE })
  }

  @Test
  @Order(3)
  fun `a card taken out goes back into the bag and the album still holds the other`() {
    client.sendMessage(TakeCardsFromAlbumCMSG(client.connectedPlayerId, albumId, listOf(cardIds.first())))

    await {
      assertEquals(listOf(cardIds.first()), bag().filter { it.itemId == BLOB_CARD }.map { it.uniqueId })
      assertEquals(listOf(cardIds.last()), client.getLastReceived(CardAlbumSMSG::class).cards.map { it.uniqueId })
    }
  }

  @Test
  @Order(4)
  fun `opening the album shows what it holds`() {
    client.sendMessage(OpenCardAlbumCMSG(client.connectedPlayerId, albumId))

    await { assertEquals(1, client.getLastReceived(CardAlbumSMSG::class).cards.size) }
  }

  private fun bag(): List<Inventory.Item> {
    val masterEntityId = connectionInfoService.getSelectedMasterEntityId(client.connectedPlayerId)

    return world.read { get(masterEntityId, Inventory::class)?.getItems().orEmpty() }
  }

  private companion object {
    const val LOGIN_ACCOUNT_ID = 64L
    const val APPLE = 1L
    const val BLOB_CARD = 840L
  }
}
