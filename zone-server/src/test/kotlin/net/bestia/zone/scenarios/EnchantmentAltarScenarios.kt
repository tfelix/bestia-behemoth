package net.bestia.zone.scenarios

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.account.AccountFactory
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.artificer.altar.BindingJobs
import net.bestia.zone.artificer.persistence.BindingJobRepository
import net.bestia.zone.crafting.RecipeRegistry
import net.bestia.zone.crafting.ecs.KnownRecipes
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.enchant.ItemEnchantmentId
import net.bestia.zone.master.MasterFactory
import net.bestia.zone.mocks.GameClientMock
import net.bestia.zone.mocks.GameClientMockFactory
import net.bestia.zone.postal.persistence.ParcelRepository
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.skill.persistence.SkillRepository
import net.bestia.zone.world.MasterSpawnPointService
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate
import java.awt.Color
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A Magic Artisan binds a Fire Brand into their own sword at an Enchantment Altar: it is refused for a shield, then
 * runs, holds the sword while it does, and posts it back branded.
 */
class EnchantmentAltarScenarios : BestiaNoSocketScenario(autoClientConnect = false) {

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

  @Autowired
  private lateinit var bindings: BindingJobs

  @Autowired
  private lateinit var jobs: BindingJobRepository

  @Autowired
  private lateinit var recipes: RecipeRegistry

  @Autowired
  private lateinit var parcels: ParcelRepository

  @Autowired
  private lateinit var skills: SkillRepository

  @Autowired
  private lateinit var transactions: TransactionTemplate

  private lateinit var client: GameClientMock

  private var masterId = 0L

  /** By identifier: recipe ids are content and move when the recipe files do. */
  private val fireBrandBlue: Long get() = recipes.ofIdentifier("BIND_FIRE_BRAND_BLUE")!!.id

  @BeforeAll
  fun createArtisan() {
    val account = accountFactory.createAccount(LOGIN_ACCOUNT_ID)
    masterId = masterFactory.create(
      account.id,
      MasterFactory.CreateMasterData(
        name = "artisan",
        hairColor = Color.RED,
        skinColor = Color.RED,
        hair = Hairstyle.HAIR_1,
        face = Face.FACE_1,
        body = BodyType.BODY_M_1,
        spawnPointId = masterSpawnPointService.ensureComputed().first().id.toInt(),
        slot = 0,
      )
    ).id
    listOf(BLUE_CRYSTAL, BLUE_FOCUS, EMBER_CORE).forEach { inventoryService.grantToMaster(masterId, it, 2) }
    inventoryService.grantToMaster(masterId, IRON_SWORD, 1)
    inventoryService.grantToMaster(masterId, SHIELD, 1)

    client = gameClientFactory.getGameClient(accountId = account.id)
    client.connect(masterId)
    val artisan = assertNotNull(skills.findByIdentifier("M_MAGIC_ARTISAN")).id
    world.modify(masterEntity()) { id ->
      get(id, KnownSkills::class)!!.learnOrUpdate(artisan, 1)
      get(id, KnownRecipes::class)!!.learn(fireBrandBlue)
    }
  }

  @AfterAll
  fun leaveNothingBehind() {
    client.disconnect()
    jobs.deleteAll()
  }

  @Test
  @Order(1)
  fun `a brand does not fit a shield, and nothing leaves the bag`() {
    val shield = uniqueIdOf(SHIELD)

    var refusal: OpError? = null
    world.modify(masterEntity()) { id -> refusal = bindings.start(this, id, ALTAR_ID, fireBrandBlue, shield) }

    assertEquals(OpError.ALTAR_ITEM_DOES_NOT_FIT, refusal)
    assertEquals(2, held(BLUE_CRYSTAL))
  }

  @Test
  @Order(2)
  fun `a binding takes the sword and the ingredients onto the Altar`() {
    val sword = uniqueIdOf(IRON_SWORD)

    world.modify(masterEntity()) { id -> bindings.start(this, id, ALTAR_ID, fireBrandBlue, sword) }

    await { assertEquals(1, jobs.findAllByStructureId(ALTAR_ID).size) }
    assertEquals(1, held(BLUE_CRYSTAL))
    assertEquals(0, held(IRON_SWORD))
  }

  @Test
  @Order(3)
  fun `a binding that holds posts the sword back with its brand`() {
    val job = jobs.findAllByStructureId(ALTAR_ID).single()
    job.chance = 1f
    job.endsAt = Instant.EPOCH
    jobs.save(job)

    bindings.resolve(job.id)

    assertNull(jobs.findAllByStructureId(ALTAR_ID).firstOrNull(), "the Altar is free again")
    val brands = transactions.execute {
      parcels.findByRecipientMasterIdOrderByLatestArrival(masterId).flatMap { parcel ->
        parcel.container.slots.mapNotNull { it.itemInstance }.filter { it.item.id == IRON_SWORD }
          .flatMap { it.enchantments(Instant.now()) }
      }
    }.orEmpty()
    assertTrue(brands.any { it.enchantment == ItemEnchantmentId.ELEMENTAL_BRAND && it.strength == 3 })
  }

  private fun held(itemId: Long): Int {
    return world.read {
      get(masterEntity(), Inventory::class)!!.getItems().filter { it.itemId == itemId && !it.equipped }.sumOf { it.amount }
    }
  }

  private fun uniqueIdOf(itemId: Long): Long {
    return world.read {
      get(masterEntity(), Inventory::class)!!.getItems().first { it.itemId == itemId && !it.equipped }.uniqueId
    }
  }

  private fun masterEntity() = connectionInfoService.getSelectedMasterEntityId(client.connectedPlayerId)

  private companion object {
    const val LOGIN_ACCOUNT_ID = 63L
    const val ALTAR_ID = 9200L
    const val IRON_SWORD = 18L
    const val BLUE_CRYSTAL = 195L
    const val BLUE_FOCUS = 813L
    const val EMBER_CORE = 106L
    const val SHIELD = 115L
  }
}
