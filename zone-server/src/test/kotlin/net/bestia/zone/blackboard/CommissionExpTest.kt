package net.bestia.zone.blackboard

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.blackboard.persistence.CommissionExpRecord
import net.bestia.zone.blackboard.persistence.CommissionExpRecordRepository
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.workexp.ExpPayout
import net.bestia.zone.workexp.FightingTimeExp
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals

class CommissionExpTest {

  private val now = Instant.parse("2026-12-02T12:00:00Z")
  private val config = BlackboardConfig()

  private val rows = ArrayList<CommissionExpRecord>()
  private val records = mockk<CommissionExpRecordRepository>(relaxed = true) {
    val saved = slot<CommissionExpRecord>()
    every { save(capture(saved)) } answers { saved.captured.also { rows += it } }
    every { findByMasterIdAndQuestId(any(), any()) } answers { rows.firstOrNull { it.masterId == firstArg() && it.questId == secondArg() } }
    every { findAllByMasterIdAndPaidAtAfterOrderByPaidAt(any(), any()) } answers {
      rows.filter { it.masterId == firstArg() && it.paidAt.isAfter(secondArg()) }.sortedBy { it.paidAt }
    }
  }
  private val payout = mockk<ExpPayout>(relaxed = true)
  private val statusEffects = mockk<StatusEffectService>(relaxed = true)
  private val masters = mockk<MasterEntityResolver> { every { playedMasterEntityOf(MASTER) } returns ENTITY }
  private val world = mockk<WorldView>(relaxed = true).also { view ->
    every { view.post(any()) } answers { firstArg<World.() -> Unit>().invoke(mockk(relaxed = true)) }
  }

  private val exp = CommissionExp(
    records, payout, statusEffects, masters, mockk(relaxed = true), world, config, FightingTimeExp(), Clock.fixed(now, ZoneOffset.UTC),
  )

  @Test
  fun `a commission is worth half of fighting for as long at its level`() {
    val fought = FightingTimeExp().expFor(30, 900.0, config.expMaxLevelShare)

    assertEquals(fought / 2, exp.estimate(30, 900.0))
  }

  @Test
  fun `trivial work pays no EXP`() {
    assertEquals(0, exp.estimate(30, 30.0))
  }

  @Test
  fun `the fourth commission of a day pays a third less, the sixth nothing`() {
    (1L..6L).forEach { quest -> exp.pay(MASTER, quest, 300) }

    verify(exactly = 3) { payout.pay(any(), ENTITY, 300) }
    verify { payout.pay(any(), ENTITY, 201) }
    verify { payout.pay(any(), ENTITY, 102) }
    verify { payout.pay(any(), ENTITY, 0) }
    verify { statusEffects.applyEffect(any(), ENTITY, StatusEffectId.COMMISSION_WEARINESS, level = 6, durationSeconds = DAY) }
  }

  @Test
  fun `a commission counts once, however many hand-ins it takes`() {
    exp.pay(MASTER, 1, 100)
    exp.pay(MASTER, 1, 100)

    assertEquals(1, rows.size)
    verify { statusEffects.applyEffect(any(), ENTITY, StatusEffectId.COMMISSION_WEARINESS, level = 1, durationSeconds = DAY) }
  }

  @Test
  fun `commissions older than a day no longer count`() {
    rows += CommissionExpRecord(MASTER, 90, now.minus(Duration.ofHours(25)), factor = 1.0)
    (1L..3L).forEach { quest -> exp.pay(MASTER, quest, 300) }

    exp.pay(MASTER, 4, 300)

    verify { payout.pay(any(), ENTITY, 201) }
  }

  private companion object {
    const val MASTER = 5L
    const val ENTITY = 50L
    const val DAY = 24 * 60 * 60.0
  }
}
