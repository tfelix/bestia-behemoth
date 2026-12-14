package net.bestia.zone.scenarios

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.account.AccountFactory
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.cards.CardDecksSMSG
import net.bestia.zone.cards.CardOrigins
import net.bestia.zone.cards.match.CardTableLoader
import net.bestia.zone.cards.net.GetCardDecksCMSG
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.CarryCapacity
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemIntent
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.item.net.UseItemCMSG
import net.bestia.zone.master.MasterFactory
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.mocks.GameClientMock
import net.bestia.zone.mocks.GameClientMockFactory
import net.bestia.zone.script.ScriptArgs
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

/**
 * One master opens a booster and a Fire starter deck, which also becomes a deck. A second starter stays sealed once
 * the bag is too full for its cards.
 */
class CardPackScenarios : BestiaNoSocketScenario(autoClientConnect = false) {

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
  private lateinit var items: ItemTemplateRegistry

  @Autowired
  private lateinit var origins: CardOrigins

  @Autowired
  private lateinit var tableLoader: CardTableLoader

  @Autowired
  private lateinit var world: WorldView

  private lateinit var client: GameClientMock

  @BeforeAll
  fun createPackOpener() {
    val account = accountFactory.createAccount(LOGIN_ACCOUNT_ID)
    val masterId = masterFactory.create(
      account.id,
      MasterFactory.CreateMasterData(
        name = "packopener",
        hairColor = Color.BLUE,
        skinColor = Color.BLUE,
        hair = Hairstyle.HAIR_1,
        face = Face.FACE_1,
        body = BodyType.BODY_M_1,
        spawnPointId = masterSpawnPointService.ensureComputed().first().id.toInt(),
        slot = 0,
      )
    ).id
    inventoryService.grantToMaster(masterId, BOOSTER, 1)
    inventoryService.grantToMaster(masterId, FIRE_STARTER, 2)

    client = gameClientFactory.getGameClient(accountId = account.id)
    client.connect(masterId)
    await { assertEquals(2, held(FIRE_STARTER)) }
  }

  @AfterAll
  fun leaveNothingBehind() {
    client.disconnect()
  }

  @Test
  @Order(1)
  fun `a booster opens into fifteen fresh cards found by the master`() {
    use(BOOSTER)

    await {
      assertEquals(0, held(BOOSTER))
      assertEquals(15, cards().size)
    }
    cards().forEach { card ->
      assertEquals(null, items.templateOf(card.itemId)?.cardSpecies)
      assertEquals("packopener", origins.of(card.uniqueId)?.foundBy)
    }
  }

  @Test
  @Order(2)
  fun `a starter deck opens into its sixty cards and is saved as a deck`() {
    use(FIRE_STARTER)

    await {
      assertEquals(1, held(FIRE_STARTER))
      assertEquals(75, cards().size)
    }
    await {
      client.sendMessage(GetCardDecksCMSG(client.connectedPlayerId))
      val deck = client.getLastReceived(CardDecksSMSG::class).decks.single()
      assertEquals("Fire Starter", deck.name)
      assertEquals(60, deck.cards.values.sum())
      assertTrue(deck.owned)
      assertEquals(tableLoader.table != null, deck.legal)
    }
  }

  @Test
  @Order(3)
  fun `a starter stays sealed when its cards do not fit in the bag`() {
    fillBagLeaving(STARTER_EXTRA_WEIGHT - 1)

    use(FIRE_STARTER)

    await { assertTrue(client.receivedAny(OperationErrorSMSG::class) { it.code == OpError.CARD_PACK_TOO_HEAVY }) }
    await { assertEquals(1, held(FIRE_STARTER)) }
    assertEquals(75, cards().size)
  }

  private fun use(itemId: Long) {
    val pack = bag().first { it.itemId == itemId }.playerItemId
    client.sendMessage(UseItemCMSG(client.connectedPlayerId, pack, ScriptArgs.EMPTY))
  }

  /** Apples, until less than [room] is left, but no less than [room] minus one apple. */
  private fun fillBagLeaving(room: Int) {
    val masterEntityId = connectionInfoService.getSelectedMasterEntityId(client.connectedPlayerId)
    val appleWeight = items.weightOf(APPLE)!!
    val free = world.read {
      getOrThrow(masterEntityId, CarryCapacity::class).max - getOrThrow(masterEntityId, Inventory::class).totalWeight
    }
    val apples = (free - room) / appleWeight + 1

    world.modify(masterEntityId) { id -> add(id, CreateItemsIntent(listOf(CreateItemIntent(APPLE, apples)))) }
    await { assertEquals(apples, held(APPLE)) }
  }

  private fun held(itemId: Long): Int {
    return bag().filter { it.itemId == itemId }.sumOf { it.amount }
  }

  private fun cards(): List<Inventory.Item> {
    return bag().filter { items.templateOf(it.itemId)?.isCard == true }
  }

  private fun bag(): List<Inventory.Item> {
    val masterEntityId = connectionInfoService.getSelectedMasterEntityId(client.connectedPlayerId)

    return world.read { get(masterEntityId, Inventory::class)?.getItems().orEmpty() }
  }

  private companion object {
    const val LOGIN_ACCOUNT_ID = 66L
    const val APPLE = 1L
    const val BOOSTER = 950L
    const val FIRE_STARTER = 951L

    /** Sixty cards of weight 1 for a starter of weight 20. */
    const val STARTER_EXTRA_WEIGHT = 40
  }
}
