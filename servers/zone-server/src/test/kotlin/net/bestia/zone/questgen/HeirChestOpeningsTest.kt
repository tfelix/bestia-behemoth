package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.ActorType
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemIntent
import net.bestia.zone.questgen.ending.QuestGear
import net.bestia.zone.questgen.heir.HeirChestOpenings
import net.bestia.zone.questgen.heir.HouseTombs
import net.bestia.zone.questgen.persistence.HeirChestOpeningRepository
import net.bestia.zone.questgen.offer.TownQuestLevels
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.seed.QuestSeed
import org.junit.jupiter.api.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class HeirChestOpeningsTest {

  private val repository = mockk<HeirChestOpeningRepository> { every { save(any()) } answers { firstArg() } }
  private val plans = mockk<StoredQuestPlanRepository> {
    every { findAllBySeedKindAndSubjectTypeAndSubjectIndex(QuestSeed.Kind.HOUSE_CLAIM, ActorType.FIGURE, LAST) } returns
      listOf(StoredQuestPlan(houseClaimPlan()))
  }
  private val levels = mockk<TownQuestLevels> { every { hardestFor(any()) } returns 5 }
  private val gear = mockk<QuestGear> { every { at(any(), finer = true) } returns CreateItemIntent(SWORD, 1) }

  private val openings = HeirChestOpenings(repository, plans, levels, gear)

  @Test
  fun `an heir takes fine gear at the level of the house's quest`() {
    every { repository.existsByDynastyAndMasterId(DYNASTY, AYLA) } returns false

    assertNotNull(openings.open(TOMB, AYLA))

    verify { gear.at(houseClaimPlan().suggestedLevel, finer = true) }
    verify { repository.save(any()) }
  }

  @Test
  fun `an heir who opened the chest before takes nothing more`() {
    every { repository.existsByDynastyAndMasterId(DYNASTY, AYLA) } returns true

    assertNull(openings.open(TOMB, AYLA))

    verify(exactly = 0) { repository.save(any()) }
  }

  private companion object {
    const val DYNASTY = 2
    const val LAST = 6
    const val AYLA = 3L
    const val SWORD = 1200L
    val TOMB = HouseTombs.Tomb(DYNASTY, LAST, settlement = 4, chest = Vec3L(10, 20, 3), chestYaw = 0f, rest = Vec3L(12, 20, 3))
  }
}
