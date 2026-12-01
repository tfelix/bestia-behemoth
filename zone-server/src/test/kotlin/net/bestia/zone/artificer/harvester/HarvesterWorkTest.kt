package net.bestia.zone.artificer.harvester

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.prop.device.DevicePause
import net.bestia.zone.world.mana.ManaConcentrationService
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HarvesterWorkTest {

  private class SettableClock(var now: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?) = this
    override fun instant() = now
  }

  /** Never climbs and never grows two, so every crystal is a plain Mana Crystal. */
  private val plain = object : Random() {
    override fun nextDouble() = 0.999
  }

  private val config = HarvesterConfig()
  private val growth = HarvesterGrowth(config)
  private val clock = SettableClock(Instant.parse("2026-12-01T00:00:00Z"))
  private var density = 1.0
  private val released = mutableListOf<Double>()
  private val mana = mockk<ManaConcentrationService> {
    every { densityAt(any()) } answers { density }
    every { release(any(), any(), any()) } answers { released.add(secondArg()); Unit }
  }
  private val items = mockk<ItemTemplateRegistry> {
    HarvesterGrowth.CRYSTALS.forEachIndexed { tier, name -> every { idOf(name) } returns CRYSTAL_BASE + tier }
    every { idOf("mana_essence") } returns ESSENCE
    every { idOf("pure_mana_essence") } returns ESSENCE + 1
    every { idOf("mana_concentrate") } returns ESSENCE + 2
    every { identifierOf(ESSENCE) } returns "mana_essence"
  }
  private val harvesters = Harvesters(mockk(relaxed = true), mockk(relaxed = true))
  private val work = HarvesterWork(harvesters, growth, config, mana, items, plain, clock)
  private val at = Vec3L(0, 0, 0)

  /** Seconds one plain crystal takes at the current density, for rank 1. */
  private fun crystalSeconds(): Long = growth.secondsPerCrystal(density, 1)!!.toLong()

  @Test
  fun `loaded dust starts a crystal at once and it lands in the tray when due`() {
    val (growing, started) = work.advance(Harvester(STRUCTURE, seedItemId = ESSENCE, seedAmount = 3), at)

    assertTrue(started)
    assertTrue(growing.isGrowing)
    assertEquals(2, growing.seedAmount)

    clock.now = clock.now.plusSeconds(crystalSeconds() + 1)
    val (done, _) = work.advance(growing, at)

    assertEquals(mapOf(CRYSTAL_BASE to 1), done.tray)
    assertTrue(done.isGrowing, "the next crystal starts from the dust left")
    assertEquals(listOf(-config.drainMotes), released)
  }

  @Test
  fun `a long downtime is caught up crystal by crystal, each starting when the last was done`() {
    val (growing, _) = work.advance(Harvester(STRUCTURE, seedItemId = ESSENCE, seedAmount = 5), at)
    val each = Duration.between(growing.jobStartedAt, growing.jobDueAt)

    clock.now = growing.jobStartedAt!!.plus(each.multipliedBy(3)).plusMillis(10)
    val (afterDowntime, _) = work.advance(growing, at)

    assertEquals(3, afterDowntime.trayAmount)
    assertEquals(growing.jobStartedAt!!.plus(each.multipliedBy(3)), afterDowntime.jobStartedAt)
    assertEquals(1, afterDowntime.seedAmount)
  }

  @Test
  fun `a full tray stops it until something is taken out`() {
    val full = Harvester(STRUCTURE, seedItemId = ESSENCE, seedAmount = 5, tray = mapOf(CRYSTAL_BASE to config.trayCapacity))

    val (still, changed) = work.advance(full, at)

    assertFalse(changed)
    assertFalse(still.isGrowing)
    assertEquals(DevicePause.OUTPUT_FULL, work.pauseOf(still, at))
  }

  @Test
  fun `no dust and no mana each say why it stands still`() {
    assertEquals(DevicePause.NO_INPUT, work.pauseOf(Harvester(STRUCTURE), at))

    density = config.minDensity / 2
    val (idle, _) = work.advance(Harvester(STRUCTURE, seedItemId = ESSENCE, seedAmount = 5), at)
    assertFalse(idle.isGrowing)
    assertEquals(DevicePause.NO_MANA, work.pauseOf(idle, at))
  }

  @Test
  fun `knocked down, the waiting crystals and the growing one give their mana back`() {
    val (growing, _) = work.advance(
      Harvester(STRUCTURE, seedItemId = ESSENCE, seedAmount = 2, tray = mapOf(CRYSTAL_BASE + 1 to 2)),
      at,
    )

    work.shatter(growing, at)

    verify { mana.release(at, growth.motesOf(1) * 2 + growth.motesOf(0), config.drainRadiusMetres) }
    assertEquals(Harvester(STRUCTURE), harvesters.of(STRUCTURE))
  }

  private companion object {
    const val STRUCTURE = 7L
    const val ESSENCE = 247L
    const val CRYSTAL_BASE = 900L
  }
}
