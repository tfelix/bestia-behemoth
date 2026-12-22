package net.bestia.zone.townsfolk.persistence

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.townsfolk.knowledge.Knowledge
import net.bestia.zone.townsfolk.knowledge.KnowledgeService
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.WorldService
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import net.bestia.zone.townsfolk.rumour.RumourKind
import net.bestia.zone.townsfolk.rumour.RumourRegistry
import net.bestia.zone.townsfolk.rumour.RumourService

/**
 * That news stops being news, and that the ledger stops holding it.
 *
 * The sweep is the half with no visible symptom. A conversation filters spent news out on the way past,
 * so a sweep that never ran would look completely correct to a player while the table grew without
 * bound - the kind of thing found a year later rather than in a test.
 */
class RumourServiceTest {

  private val repository = mockk<RumourRepository>(relaxed = true).also {
    // `save` is generic, so a relaxed mock hands back an Object the call site cannot cast.
    every { it.save(any<Rumour>()) } answers { firstArg() }
  }
  private val knowledge = mockk<KnowledgeService>(relaxed = true)
  private val clock = mockk<BestiaClock>()
  private val worldService = mockk<WorldService>(relaxed = true)

  private val async = mockk<AsyncJobExecutor>().also {
    // Inline, so a write is observable in the same breath as the call that caused it.
    every { it.submit(any(), any()) } answers { secondArg<() -> Unit>().invoke() }
  }

  private val registry = RumourRegistry(repository, async, worldService)
  private val sut = RumourService(registry, knowledge, worldService, clock)

  @Test
  fun `spent news is dropped and current news is kept`() {
    onDay(100.0)
    registry.add(TOWN, RumourKind.BOSS_SLAIN, "", 80.0, expiresOnDay = 90.0, strength = 1.0)
    registry.add(TOWN, RumourKind.BOSS_SLAIN, "", 95.0, expiresOnDay = 130.0, strength = 1.0)

    assertEquals(2, registry.size)

    sut.forgetExpired()

    assertEquals(1, registry.size, "the expired row should be gone and the current one kept")
    assertTrue(registry.heardBy(TOWN).single().expiresOnDay == 130.0)
  }

  @Test
  fun `news carried to a town is told there until the day it is forgotten where it came from`() {
    onDay(100.0)
    val told = registry.add(TOWN, RumourKind.TOWN_FELL, "Nname=Karth", 95.0, expiresOnDay = 130.0, strength = 0.8)

    assertTrue(sut.retell(told, OTHER_TOWN))

    val carried = registry.heardBy(OTHER_TOWN).single()
    assertTrue(carried.isSameNewsAs(told))
    assertEquals(100.0 to 130.0, carried.postedOnDay to carried.expiresOnDay)
    verify { knowledge.forget(OTHER_TOWN) }
  }

  @Test
  fun `a town is not told what it knows already, or what is too old to be news`() {
    onDay(100.0)
    val told = registry.add(TOWN, RumourKind.TOWN_FELL, "", 95.0, expiresOnDay = 130.0, strength = 0.8)
    val spent = registry.add(TOWN, RumourKind.BOSS_SLAIN, "", 60.0, expiresOnDay = 90.0, strength = 0.8)
    sut.retell(told, OTHER_TOWN)

    assertEquals(false, sut.retell(told, OTHER_TOWN))
    assertEquals(false, sut.retell(spent, OTHER_TOWN))
    assertEquals(1, registry.heardBy(OTHER_TOWN).size)
  }

  @Test
  fun `a swept town forgets what it knew, so the news stops being offered`() {
    onDay(100.0)
    registry.add(TOWN, RumourKind.BOSS_SLAIN, "", 80.0, expiresOnDay = 90.0, strength = 1.0)

    sut.forgetExpired()

    verify { knowledge.forget(TOWN) }
  }

  @Test
  fun `a sweep with nothing to do touches nothing`() {
    onDay(100.0)
    registry.add(TOWN, RumourKind.BOSS_SLAIN, "", 95.0, expiresOnDay = 130.0, strength = 1.0)

    sut.forgetExpired()

    assertEquals(1, registry.size)
    // The cache is expensive to rebuild, and a sweep that invalidated every town holding any news at
    // all would do it every three minutes for as long as the news lasted.
    verify(exactly = 0) { knowledge.forget(any()) }
  }

  @Test
  fun `a town whose last news expires drops out of the registry entirely`() {
    onDay(100.0)
    registry.add(TOWN, RumourKind.BOSS_SLAIN, "", 80.0, expiresOnDay = 90.0, strength = 1.0)

    sut.forgetExpired()

    assertTrue(registry.settlementsWithNews().isEmpty(), "an empty town should not keep an empty list")
  }

  @Test
  fun `news about a date is worth more the nearer the date is`() {
    onDay(100.0)
    sut.tell(listOf(TOWN), RumourKind.WANDERER_COMING, untilDay = 104.0)

    val news = registry.heardBy(TOWN).single()
    assertTrue(news.importanceOn(100.0) < news.importanceOn(102.0))
    assertTrue(news.importanceOn(102.0) < news.importanceOn(103.9))
    assertTrue(news.hasExpired(104.0))
  }

  @Test
  fun `news that turned out wrong is taken back everywhere, and only that`() {
    onDay(100.0)
    val wrong = mapOf("who" to Knowledge.Slot.Token("A"))
    sut.tell(listOf(TOWN, OTHER_TOWN), RumourKind.WANDERER_COMING, wrong)
    sut.tell(listOf(TOWN), RumourKind.WANDERER_COMING, mapOf("who" to Knowledge.Slot.Token("B")))
    sut.tell(listOf(TOWN), RumourKind.WANDERER_WAS_HERE, wrong)

    sut.retract(RumourKind.WANDERER_COMING) { it == wrong }

    assertEquals(2, registry.heardBy(TOWN).size)
    assertTrue(registry.heardBy(OTHER_TOWN).isEmpty())
  }

  private fun onDay(day: Double) {
    every { clock.now() } returns mockk(relaxed = true) { every { absoluteDay } returns day }
  }

  private companion object {
    const val TOWN = 3
    const val OTHER_TOWN = 4
  }
}
