package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.DynastyRecord
import net.bestia.worldgen.core.EventKind
import net.bestia.worldgen.core.FigureRecord
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.guild.GuildInfoReader
import net.bestia.zone.guild.GuildService
import net.bestia.zone.quest.QuestStageDoneEvent
import net.bestia.zone.questgen.ending.HouseClaims
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import java.util.Optional

class HouseClaimsTest {

  private val plans = mockk<StoredQuestPlanRepository> { every { findByQuestId(QUEST) } returns StoredQuestPlan(houseClaimPlan()) }
  private val masters = mockk<MasterRepository> {
    every { findById(AYLA) } returns Optional.of(mockk<Master> { every { name } returns "Ayla" })
  }
  private val chronicle = mockk<LivingChronicle>(relaxed = true)
  private val guildInfo = mockk<GuildInfoReader> { every { guildIdOfMaster(AYLA) } returns GUILD }
  private val guilds = mockk<GuildService>(relaxed = true)
  private val worldService = mockk<WorldService> {
    // The plan's last ruler is figure 6, of house 2.
    every { generated.world.chronicle.figures } returns List(7) { mockk<FigureRecord> { every { dynasty } returns 2 } }
    every { generated.world.chronicle.dynasties } returns List(3) { DynastyRecord(it, nameSeed = 70L + it, 9, 1, 3, 10, 300, -1) }
  }

  private val claims = HouseClaims(plans, masters, chronicle, guildInfo, guilds, worldService)

  @Test
  fun `the guild of the master who lays the rubbing becomes the house's heir`() {
    claims.onStageDone(QuestStageDoneEvent(QUEST, AYLA, stage = 3, wasLast = true))

    verify { chronicle.record(EventKind.HOUSE_CLAIMED, houseClaimPlan().seed.let { listOf(it.subject) + it.others }, by = LivingChronicle.Doer(AYLA, "Ayla")) }
    verify { guilds.becomeHeirOf(GUILD, 2, "Varn", 72L) }
  }

  @Test
  fun `a step before the last claims nothing`() {
    claims.onStageDone(QuestStageDoneEvent(QUEST, AYLA, stage = 2, wasLast = false))

    verify(exactly = 0) { guilds.becomeHeirOf(any(), any(), any(), any()) }
  }

  private companion object {
    const val QUEST = 12L
    const val AYLA = 3L
    const val GUILD = 40L
  }
}
