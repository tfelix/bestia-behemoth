package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.world.settlement.TownCovering
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import kotlin.test.Test

class ForgeCustomTest {

  private var godsDay = false

  private val towns = mockk<TownCovering> {
    every { settlementAt(any()) } returns null
    every { settlementAt(IN_TOWN) } returns TOWN
  }
  private val calendar = mockk<FeastCalendar> { every { isGodsDay(TOWN, any()) } answers { godsDay } }
  private val honor = mockk<HonorService>(relaxed = true)
  private val clock = mockk<BestiaClock> {
    every { now() } returns BestiaDateTime(year = 1, month = 1, day = 1, hour = 12, minute = 0, second = 0)
  }
  private val custom = ForgeCustom(towns, calendar, honor, clock)

  @Test
  fun `working a station in town on its god's day breaks the custom`() {
    godsDay = true

    custom.stationWorked(mockk(), MASTER, IN_TOWN)

    verify(exactly = 1) { honor.record(any(), HonorAct.BREAK_CUSTOM, MASTER, IN_TOWN) }
  }

  @Test
  fun `any other day, or outside a town, it is only work`() {
    custom.stationWorked(mockk(), MASTER, IN_TOWN)
    godsDay = true
    custom.stationWorked(mockk(), MASTER, Vec3L(9_000, 9_000, 0))

    verify(exactly = 0) { honor.record(any(), any(), any(), any()) }
  }

  private companion object {
    const val TOWN = 3
    const val MASTER = 42L
    val IN_TOWN = Vec3L(100, 100, 20)
  }
}
