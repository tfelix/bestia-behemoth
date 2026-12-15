package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.Domain
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectDefinitionRegistry
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.status.StatusEffectScriptRegistry
import net.bestia.zone.boot.StatusEffectImporterBootRunner
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.pantheon.PatronBlessings.Outcome
import net.bestia.zone.pantheon.blessing.FortuneBlessing
import net.bestia.zone.pantheon.blessing.InsightBlessing
import net.bestia.zone.pantheon.blessing.PatronBlessing
import net.bestia.zone.pantheon.blessing.ValorBlessing
import net.bestia.zone.pantheon.blessing.VigorBlessing
import net.bestia.zone.pantheon.blessing.WardBlessing
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class PatronBlessingsTest {

  private var today = BestiaDateTime(year = 1, month = 1, day = 1, hour = 12, minute = 0, second = 0)
  private var feastToday = false

  private val patrons = mockk<TownPatrons>().also {
    every { it.of(any()) } returns null
    every { it.of(TOWN) } returns TownPatron(TOWN, 0, Domain.HUNT, null)
  }
  private val clock = mockk<BestiaClock>().also { every { it.now() } answers { today } }
  private val feasts = object : FeastDays {
    override fun isPatronFeast(settlement: Int, day: Long): Boolean {
      return feastToday
    }
  }
  private val statusEffects = StatusEffectService(
    StatusEffectDefinitionRegistry().also { StatusEffectImporterBootRunner(it).run() },
    StatusEffectScriptRegistry(listOf(ValorBlessing(), VigorBlessing(), InsightBlessing(), FortuneBlessing(), WardBlessing())),
  )
  private val secondPatrons = mockk<SecondPatrons> { every { of(any()) } returns null }
  private val blessings = PatronBlessings(patrons, statusEffects, clock, secondPatrons, feasts)
  private val world = testWorld()

  @Test
  fun `a master is blessed once a day with the god's theme`() {
    val master = master()

    assertEquals(Outcome.BLESSED, blessings.bless(world, master, TOWN))
    assertEquals(Outcome.ALREADY_TODAY, blessings.bless(world, master, TOWN))
    assertEquals(1, levelOf(master, StatusEffectId.VALOR_BLESSING))
  }

  @Test
  fun `a forgotten god the town took in blesses alongside its own`() {
    every { secondPatrons.of(TOWN) } returns TownPatron(TOWN, 3, Domain.SEA, null)
    val master = master()

    assertEquals(Outcome.BLESSED, blessings.bless(world, master, TOWN))

    assertEquals(1, levelOf(master, StatusEffectId.VALOR_BLESSING))
    assertEquals(1, levelOf(master, StatusEffectId.WARD_BLESSING))
  }

  @Test
  fun `the next day brings a new blessing`() {
    val master = master()
    blessings.bless(world, master, TOWN)

    today = today.copy(day = 2)

    assertEquals(Outcome.BLESSED, blessings.bless(world, master, TOWN))
  }

  @Test
  fun `the feast blesses at the stronger level`() {
    val master = master()
    feastToday = true

    assertEquals(Outcome.BLESSED_FOR_FEAST, blessings.bless(world, master, TOWN))
    assertEquals(2, levelOf(master, StatusEffectId.VALOR_BLESSING))
  }

  @Test
  fun `a master in the god's favour keeps it, and the day's blessing for later`() {
    val master = master()
    statusEffects.applyEffect(
      world, master, StatusEffectId.VALOR_BLESSING, PatronBlessing.FAVOUR_LEVEL, durationSeconds = 86_400.0, potency = PatronBlessing.FAVOUR_POTENCY,
    )

    assertEquals(Outcome.IN_FAVOUR, blessings.bless(world, master, TOWN))
    assertEquals(2, levelOf(master, StatusEffectId.VALOR_BLESSING))
  }

  @Test
  fun `an idol in the wild blesses once a day, apart from the town`() {
    val master = master()
    blessings.bless(world, master, TOWN)

    assertEquals(Outcome.BLESSED, blessings.blessAtIdol(world, master, IDOL, Domain.SEA))
    assertEquals(Outcome.ALREADY_TODAY, blessings.blessAtIdol(world, master, IDOL, Domain.SEA))
    assertEquals(Outcome.BLESSED, blessings.blessAtIdol(world, master, OTHER_IDOL, Domain.SEA))
    assertEquals(1, levelOf(master, StatusEffectId.WARD_BLESSING))
  }

  @Test
  fun `a town without a god blesses nobody`() {
    assertEquals(Outcome.NO_GOD, blessings.bless(world, master(), 99))
  }

  private fun master(): EntityId {
    return world.createEntity { id ->
      add(id, Master(masterId = id * 10, name = "Pilgrim"))
      add(id, StatusEffects())
    }
  }

  private fun levelOf(master: EntityId, effect: StatusEffectId): Int? {
    return world.get(master, StatusEffects::class)!!.activeEffects.firstOrNull { it.definitionId == effect.id }?.level
  }

  private companion object {
    const val TOWN = 3
    const val IDOL = 77L
    const val OTHER_IDOL = 78L
  }
}
