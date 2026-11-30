package net.bestia.zone.workexp

import io.mockk.mockk
import net.bestia.zone.battle.ecs.level.LevelUpExperienceCalculator
import net.bestia.zone.config.WorkExpConfig
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.item.GatheringExp
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.session.ConnectionInfoService
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** A fixed instant late enough that a ledger that never paid holds a full bank. */
val WORK_EXP_TEST_CLOCK: Clock = Clock.fixed(Instant.ofEpochSecond(1_800_000_000L), ZoneOffset.UTC)

fun testWorkExpService(
  sessions: ConnectionInfoService = mockk(relaxed = true),
  levies: List<ExpLevy> = emptyList(),
  config: WorkExpConfig = WorkExpConfig(),
  clock: Clock = WORK_EXP_TEST_CLOCK,
): WorkExpService {
  val masters = MasterEntityResolver(sessions)
  return WorkExpService(WorkExpCalculator(config, LevelUpExperienceCalculator()), config, masters, ExpPayout(masters, levies), clock)
}

fun testGatheringExp(
  workExp: WorkExpService = testWorkExpService(),
  config: WorkExpConfig = WorkExpConfig(),
): GatheringExp = GatheringExp(ItemStatCatalog(), workExp, config)
