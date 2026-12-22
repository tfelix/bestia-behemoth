package net.bestia.zone.account.persistence

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.master.status.EffortValueCostCalculator
import net.bestia.zone.master.status.StatusAttribute
import net.bestia.zone.world.SpawnPointAvailability
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.awt.Color
import java.util.Optional
import net.bestia.zone.account.BodyType
import net.bestia.zone.account.Face
import net.bestia.zone.account.Hairstyle
import net.bestia.zone.master.GeneralMasterException
import net.bestia.zone.master.InvalidMasterNameException
import net.bestia.zone.master.MasterFactory

class MasterFactoryTest {

  private val accountRepository = mockk<AccountRepository>()
  private val spawnPoints = mockk<SpawnPointAvailability>(relaxed = true)

  private val factory = MasterFactory(
    accountRepository = accountRepository,
    masterRepository = mockk(relaxed = true),
    availability = spawnPoints,
    entityIdGenerator = mockk(relaxed = true),
    statusEffectPersistenceService = mockk(relaxed = true),
    effortValueCostCalculator = EffortValueCostCalculator(),
    chartService = mockk(relaxed = true),
    worldService = mockk(relaxed = true),
    itemRepository = mockk(relaxed = true),
    inventoryService = mockk(relaxed = true),
  )

  init {
    every { accountRepository.findById(ACCOUNT_ID) } returns Optional.of(Account(ACCOUNT_ID))
  }

  /**
   * Costing each value point by point in `Int` wraps around: this distribution "costs" exactly the creation
   * budget while asking for two billion strength.
   */
  @Test
  fun `an effort value far beyond the budget is refused before it is priced`() {
    val overflowing = StatusAttribute.entries.associateWith { 1 } +
      mapOf(StatusAttribute.STRENGTH to 2_147_472_018, StatusAttribute.AGILITY to 138_536)

    assertThrows<GeneralMasterException> {
      factory.create(ACCOUNT_ID, createData(overflowing))
    }

    verify(exactly = 0) { spawnPoints.offered() }
  }

  /** Other players read a master's name, so it must not reorder or disguise itself. */
  @Test
  fun `a name that hides a direction override is refused`() {
    assertThrows<InvalidMasterNameException> {
      factory.create(ACCOUNT_ID, createData(StatusAttribute.entries.associateWith { 1 }, name = "Bob\u202Enimda"))
    }
  }

  @Test
  fun `a name with punctuation is refused`() {
    listOf("Bob!", "Bob-Bob", "Bob_2", "O'Neil").forEach { name ->
      assertThrows<InvalidMasterNameException>(name) {
        factory.create(ACCOUNT_ID, createData(StatusAttribute.entries.associateWith { 1 }, name = name))
      }
    }
  }

  /** The column is [Master.MAX_NAME_LENGTH] wide: one more is refused, and exactly that many is not. */
  @Test
  fun `a name is limited to the width of its column`() {
    val evenly = MasterFactory.evenlySpreadEffortValues()

    assertThrows<InvalidMasterNameException> {
      factory.create(ACCOUNT_ID, createData(evenly, name = "a".repeat(Master.MAX_NAME_LENGTH + 1)))
    }

    // Past the name check, this stops at the world offering no spawn point, which the relaxed mock leaves empty.
    assertThrows<GeneralMasterException> {
      factory.create(ACCOUNT_ID, createData(evenly, name = "a".repeat(Master.MAX_NAME_LENGTH)))
    }
  }

  @Test
  fun `a name with an accent is not refused as invalid`() {
    assertThrows<GeneralMasterException> {
      factory.create(ACCOUNT_ID, createData(MasterFactory.evenlySpreadEffortValues(), name = "René Zoë"))
    }
  }

  /** An account only has so many slots, and the client only ever offers the ones it has. */
  @Test
  fun `a slot beyond the account's slot count is refused before a spawn point is looked up`() {
    val evenly = MasterFactory.evenlySpreadEffortValues()

    listOf(-1, Account.DEFAULT_MASTER_SLOT_COUNT, Int.MAX_VALUE).forEach { slot ->
      assertThrows<GeneralMasterException>("slot $slot") {
        factory.create(ACCOUNT_ID, createData(evenly, slot = slot))
      }
    }

    verify(exactly = 0) { spawnPoints.offered() }
  }

  /** The point of pinning: a taken slot is never quietly given to a second master. */
  @Test
  fun `a slot that already holds a master is refused`() {
    every { accountRepository.findById(ACCOUNT_ID) } returns Optional.of(accountWithMasterInSlot(1))

    assertThrows<GeneralMasterException> {
      factory.create(ACCOUNT_ID, createData(MasterFactory.evenlySpreadEffortValues(), slot = 1))
    }

    verify(exactly = 0) { spawnPoints.offered() }
  }

  @Test
  fun `a face or hairstyle the body has no model of is refused`() {
    val evenly = MasterFactory.evenlySpreadEffortValues()

    BodyType.entries.forEach { body ->
      assertThrows<GeneralMasterException> {
        factory.create(ACCOUNT_ID, createData(evenly, body = body, face = Face.FACE_2))
      }
      assertThrows<GeneralMasterException> {
        factory.create(ACCOUNT_ID, createData(evenly, body = body, hair = Hairstyle.HAIR_2))
      }
    }

    verify(exactly = 0) { spawnPoints.offered() }
  }

  @Test
  fun `every face and hairstyle of a body gets past the look check`() {
    val looks = BodyType.entries.flatMap { body ->
      body.faces.flatMap { face -> body.hairstyles.map { hair -> Triple(body, face, hair) } }
    }

    looks.forEach { (body, face, hair) ->
      // Past the look check, this stops at the world offering no spawn point, which the relaxed mock leaves empty.
      assertThrows<GeneralMasterException> {
        factory.create(
          ACCOUNT_ID,
          createData(MasterFactory.evenlySpreadEffortValues(), body = body, face = face, hair = hair)
        )
      }
    }

    verify(exactly = looks.size) { spawnPoints.offered() }
  }

  private fun accountWithMasterInSlot(slot: Int): Account {
    val account = Account(ACCOUNT_ID)
    account.master.add(
      Master(
        account = account,
        slot = slot,
        name = "Resident",
        hairColor = Color.BLACK,
        skinColor = Color.WHITE,
        hair = Hairstyle.HAIR_1,
        face = Face.FACE_1,
        body = BodyType.BODY_M_1
      )
    )
    return account
  }

  private fun createData(
    effortValues: Map<StatusAttribute, Int>,
    name: String = "Tester",
    slot: Int = 0,
    body: BodyType = BodyType.BODY_M_1,
    face: Face = Face.FACE_1,
    hair: Hairstyle = Hairstyle.HAIR_1
  ): MasterFactory.CreateMasterData {
    return MasterFactory.CreateMasterData(
      name = name,
      hairColor = Color.BLACK,
      skinColor = Color.WHITE,
      hair = hair,
      face = face,
      body = body,
      spawnPointId = 1,
      slot = slot,
      effortValues = effortValues
    )
  }

  private companion object {
    const val ACCOUNT_ID = 1L
  }
}
