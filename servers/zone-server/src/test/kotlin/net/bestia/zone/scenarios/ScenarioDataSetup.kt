package net.bestia.zone.scenarios

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.account.persistence.Account
import net.bestia.zone.account.AccountFactory
import net.bestia.zone.account.persistence.AccountRepository
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.master.MasterFactory
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.account.persistence.findByIdOrThrow
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.bestia.persistence.BestiaRepository
import net.bestia.zone.master.bestia.PlayerBestiaCreateOperation
import net.bestia.zone.master.bestia.PlayerBestiaCreateOperation.PlayerBestiaCreateData
import net.bestia.zone.bestia.persistence.findByIdOrThrow
import net.bestia.zone.geometry.Vec3
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.account.persistence.LearnedSkill
import net.bestia.zone.account.persistence.LearnedSkillRepository
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.persistence.SkillRepository
import net.bestia.zone.skill.persistence.findByIdentifier
import net.bestia.zone.world.MasterSpawnPointService
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.ApplicationContext
import org.springframework.context.annotation.Profile
import org.springframework.context.support.GenericApplicationContext
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.awt.Color

@Component
@Profile("test")
class ScenarioDataSetup(
  private val accountFactory: AccountFactory,
  private val masterFactory: MasterFactory,
  private val accountRepository: AccountRepository,
  private val bestiaRepository: BestiaRepository,
  private val playerBestiaCreateOperation: PlayerBestiaCreateOperation,
  private val masterSpawnPointService: MasterSpawnPointService,
  private val skillRepository: SkillRepository,
  private val learnedSkillRepository: LearnedSkillRepository,
  private val masterRepository: MasterRepository,
  private val applicationContext: ApplicationContext
) {

  /**
   * Every master needs a spawn point, and the fixture masters have no preference - they take the first
   * candidate the generated world offers.
   */
  private fun defaultSpawnPointId(): Int = masterSpawnPointService.ensureComputed().first().id.toInt()

  /**
   * Gives a master Basic Skill at full rank.
   *
   * Without it every scenario that chats or forms a party would be testing
   * [net.bestia.zone.skill.BasicSkillGate] instead of what it is about - a fresh master holds
   * rank 0, and rank 2 is what chat needs. Written as a row rather than invested through
   * `MasterSkillTreeService`, which needs a live entity and so cannot be used before anyone has selected the
   * master.
   *
   * Deliberately does not touch [Master.skillPoints]: a master keeps the points
   * `MasterFactory.STARTING_SKILL_POINTS` gave it, so a scenario about *spending* points still has some.
   *
   * Public because a scenario that creates its own master through the real `CreateMasterCMSG` flow needs the
   * same grant, and two copies of it would drift - see `MultiPlayerJourneyScenario`.
   */
  fun grantFullBasicSkill(masterId: Long) {
    val basicSkill = skillRepository.findByIdentifier(SkillId.M_BASIC_SKILL)
      ?: error("skills.yml has no ${SkillId.M_BASIC_SKILL}; the scenario fixtures cannot open the chat gate")

    learnedSkillRepository.save(
      LearnedSkill(
        skill = basicSkill,
        level = FIXTURE_BASIC_SKILL_LEVEL,
        master = masterRepository.findByIdOrThrow(masterId)
      )
    )
  }

  /**
   * Puts a master back on its ward stone. A new master is scattered around the stone, which can leave two
   * fixture players 14 tiles apart and outside the ten-tile range that trade, chat and party scenarios assume.
   *
   * Public for the reason [grantFullBasicSkill] is: a scenario creating its own master needs it too.
   */
  fun standOnWardStone(masterId: Long): Vec3L {
    val master = masterRepository.findByIdOrThrow(masterId)
    master.currentPosition = master.spawnPosition
    masterRepository.save(master)
    return master.spawnPosition
  }

  /**
   * We need to do it like this because our YML loader needs to run first to setup the mob
   * data so we can not initialize the test data inside a bean because the YML would not be loaded
   * in time.
   */
  @Component
  @Profile("test")
  @ConditionalOnProperty("test.scenario-data", havingValue = "true", matchIfMissing = true)
  @Order(Ordered.LOWEST_PRECEDENCE)
  class TestDataInitializer(
    private val scenarioDataSetup: ScenarioDataSetup
  ) : ApplicationRunner {
    override fun run(args: ApplicationArguments?) {
      scenarioDataSetup.setupTestData()
    }
  }

  data class TestFixture(
    val account1: AccountData,
    val account2: AccountData,
    val account3: AccountData,
    val bestia1: Bestia,
    /**
     * Two masters on two accounts that no scenario logs in with, for tests that change a bag in the database.
     * Scenarios play the other accounts' masters; grants left in their bags made a later scenario's grant overflow.
     */
    val itemTestMasterIds: List<Long>
  ) {
    data class AccountData(
      val account: Account,
      val masterIds: List<Long>
    )
  }

  /**
   * Deliberately **not** `@Transactional`. [MasterFactory.create] runs `REQUIRES_NEW` and re-reads the
   * account by id, so it executes on its own connection and cannot see rows an enclosing transaction
   * has written but not committed - wrapping this method makes every `create` here fail with
   * [net.bestia.zone.account.AccountNotFoundException]. Letting each repository call commit on its own
   * keeps the accounts visible to the inner transaction.
   */
  fun setupTestData() {
    LOG.info { "Creating scenario test data..." }

    // Create test data after all runners (mob import) have completed
    val account1 = createAccount1()
    val account2 = createAccount2()
    val account3 = createAccount3()

    val testFixture = TestFixture(
      account1,
      account2,
      account3,
      bestiaRepository.findByIdOrThrow(1),
      listOf(
        createItemTestMaster(ITEM_TEST_ACCOUNT_A, "itemtesta"),
        createItemTestMaster(ITEM_TEST_ACCOUNT_B, "itemtestb")
      )
    )

    // Register TestFixture as a singleton bean for injection in tests
    if (applicationContext is GenericApplicationContext) {
      val beanFactory = applicationContext.beanFactory
      beanFactory.registerSingleton("testFixture", testFixture)
    }
  }

  fun createAccount1(): TestFixture.AccountData {
    val account1 = accountFactory.createAccount(1L)

    val createMasterData1 = MasterFactory.CreateMasterData(
      name = "player1",
      hairColor = Color.BLUE,
      skinColor = Color.BLUE,
      hair = Hairstyle.HAIR_1,
      face = Face.FACE_1,
      body = BodyType.BODY_M_1,
      spawnPointId = defaultSpawnPointId(),
      slot = 0
    )
    // Taken from the return value rather than from `account1.master`: without a surrounding transaction
    // that collection is a detached lazy proxy, and the master was written by a different persistence
    // context anyway.
    val master1 = masterFactory.create(account1.id, createMasterData1)

    grantFullBasicSkill(master1.id)
    val wardStone1 = standOnWardStone(master1.id)

    LOG.info { "Account 1 (ID: ${account1.id}) created" }

    // The bestias stand with their masters. The origin is cold ocean: a fixture bestia there froze to death within
    // four minutes, and it lives as long as the shared test context.
    // add 1. bestia to first master.
    playerBestiaCreateOperation.createAndSpawn(
      master1.id,
      PlayerBestiaCreateData(
        bestiaIdentifier = "blob",
        spawnPosition = wardStone1
      )
    )

    // add 2. bestia to first master.
    playerBestiaCreateOperation.createAndSpawn(
      master1.id,
      PlayerBestiaCreateData(
        bestiaIdentifier = "blob",
        spawnPosition = wardStone1
      )
    )

    val createMasterData2 = MasterFactory.CreateMasterData(
      name = "player1alt",
      hairColor = Color.BLUE,
      skinColor = Color.BLUE,
      hair = Hairstyle.HAIR_1,
      face = Face.FACE_1,
      body = BodyType.BODY_M_1,
      spawnPointId = defaultSpawnPointId(),
      slot = 1
    )
    val master2 = masterFactory.create(account1.id, createMasterData2)
    grantFullBasicSkill(master2.id)
    standOnWardStone(master2.id)

    // add bestia to second master. Far from the ward stone, so OwnedEntitySyncScenario can tell that player 1 is not
    // sent it.
    playerBestiaCreateOperation.createAndSpawn(
      master2.id,
      PlayerBestiaCreateData(
        bestiaIdentifier = "doom_master_of_doom",
        spawnPosition = Vec3L.ZERO
      )
    )

    // No save of account1 here: MasterFactory persisted both masters in its own committed transactions,
    // and re-saving a detached Account whose master collection was never initialized adds nothing.

    return TestFixture.AccountData(
      account = account1,
      masterIds = listOf(
        master1.id,
        master2.id
      )
    )
  }

  fun createAccount2(): TestFixture.AccountData {
    val account2 = accountFactory.createAccount(2L)

    LOG.info { "Account 2 (ID: ${account2.id}) created" }

    val createMasterData = MasterFactory.CreateMasterData(
      name = "player2",
      hairColor = Color.BLUE,
      skinColor = Color.BLUE,
      hair = Hairstyle.HAIR_1,
      face = Face.FACE_1,
      body = BodyType.BODY_M_1,
      spawnPointId = defaultSpawnPointId(),
      slot = 0
    )
    val master = masterFactory.create(account2.id, createMasterData)
    grantFullBasicSkill(master.id)
    standOnWardStone(master.id)

    return TestFixture.AccountData(
      account = account2,
      masterIds = listOf(
        master.id
      )
    )
  }

  fun createAccount3(): TestFixture.AccountData {
    val account3 = accountFactory.createAccount(3L)

    val createMasterData = MasterFactory.CreateMasterData(
      name = "player3",
      hairColor = Color.BLUE,
      skinColor = Color.BLUE,
      hair = Hairstyle.HAIR_1,
      face = Face.FACE_1,
      body = BodyType.BODY_M_1,
      spawnPointId = defaultSpawnPointId(),
      slot = 0
    )
    val master = masterFactory.create(account3.id, createMasterData)
    grantFullBasicSkill(master.id)
    standOnWardStone(master.id)

    LOG.info { "Account 3 (ID: ${account3.id}) created" }

    return TestFixture.AccountData(
      account = account3,
      masterIds = listOf(
        master.id
      )
    )
  }

  private fun createItemTestMaster(accountId: Long, name: String): Long {
    val account = accountFactory.createAccount(accountId)
    val master = masterFactory.create(
      account.id,
      MasterFactory.CreateMasterData(
        name = name,
        hairColor = Color.BLUE,
        skinColor = Color.BLUE,
        hair = Hairstyle.HAIR_1,
        face = Face.FACE_1,
        body = BodyType.BODY_M_1,
        spawnPointId = defaultSpawnPointId(),
        slot = 0
      )
    )

    return master.id
  }

  companion object {
    /** Full rank, so no scenario has to know which of the five unlocks it happens to need. */
    private const val FIXTURE_BASIC_SKILL_LEVEL = 5

    /** Clear of the accounts `MasterCreateScenario` creates. */
    private const val ITEM_TEST_ACCOUNT_A = 101L
    private const val ITEM_TEST_ACCOUNT_B = 102L

    private val LOG = KotlinLogging.logger { }
  }
}
