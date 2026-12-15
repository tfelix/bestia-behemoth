package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import net.bestia.worldgen.core.Domain
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.ActiveStatusEffect
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectDefinitionRegistry
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.status.StatusEffectScriptRegistry
import net.bestia.zone.boot.StatusEffectImporterBootRunner
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.pantheon.blessing.FortuneBlessing
import net.bestia.zone.pantheon.blessing.InsightBlessing
import net.bestia.zone.pantheon.blessing.PatronBlessing
import net.bestia.zone.pantheon.blessing.ValorBlessing
import net.bestia.zone.pantheon.blessing.VigorBlessing
import net.bestia.zone.pantheon.blessing.WardBlessing
import net.bestia.zone.pantheon.persistence.TempleFavour
import net.bestia.zone.pantheon.persistence.TempleFavourRepository
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.MasterPresenceChangedEvent
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class TempleFavoursTest {

  private val world = testWorld()
  private val master = world.createEntity { id ->
    add(id, Master(masterId = MASTER, name = "Ayla"))
    add(id, StatusEffects())
  }
  private val view = mockk<WorldView> { every { post(any()) } answers { firstArg<World.() -> Unit>().invoke(world) } }

  private val rows = ArrayList<TempleFavour>()
  private val repository = mockk<TempleFavourRepository> {
    every { findByMasterIdAndTheme(any(), any()) } answers { rows.firstOrNull { it.masterId == firstArg() && it.theme == secondArg() } }
    every { save(any()) } answers { firstArg<TempleFavour>().also { if (it !in rows) rows += it } }
    every { findAllByMasterIdAndLastsUntilAfter(any(), any()) } answers {
      rows.filter { it.masterId == firstArg() && it.lastsUntil.isAfter(secondArg()) }
    }
  }
  private val patrons = mockk<TownPatrons> { every { of(TOWN) } returns TownPatron(TOWN, 0, Domain.HUNT, null) }
  private val statusEffects = StatusEffectService(
    StatusEffectDefinitionRegistry().also { StatusEffectImporterBootRunner(it).run() },
    StatusEffectScriptRegistry(listOf(ValorBlessing(), VigorBlessing(), InsightBlessing(), FortuneBlessing(), WardBlessing())),
  )
  private var online = mapOf(ACCOUNT to MASTER)
  private val sessions = mockk<ConnectionInfoService> { every { activeMasters() } answers { online } }
  private val masters = mockk<MasterEntityResolver> { every { selectedMasterEntityOf(ACCOUNT) } returns master }
  private val asyncJobs = mockk<AsyncJobExecutor> {
    val job = slot<() -> Unit>()
    every { submit(any(), capture(job)) } answers { job.captured() }
  }
  private var now = Instant.parse("2026-12-07T12:00:00Z")
  private val clock = mockk<Clock> { every { instant() } answers { now } }

  private val favours = TempleFavours(
    repository, patrons, statusEffects, view, sessions, asyncJobs, TempleConfig(), clock, masters,
  )

  @Test
  fun `the god favours a master who is played with its blessing at feast strength for a day`() {
    favours.grant(listOf(MASTER), TOWN)

    val valor = valorOf()
    assertEquals(PatronBlessing.FAVOUR_LEVEL to PatronBlessing.FAVOUR_POTENCY, valor.level to valor.potency)
    assertEquals(Duration.ofHours(24).seconds.toFloat(), valor.remainingSeconds)
  }

  @Test
  fun `a master gets the rest of the day's favour when played again`() {
    online = emptyMap()
    favours.grant(listOf(MASTER), TOWN)
    assertEquals(emptyList(), world.get(master, StatusEffects::class)!!.activeEffects)

    now = now.plus(Duration.ofHours(10))
    online = mapOf(ACCOUNT to MASTER)
    favours.onPresenceChanged(MasterPresenceChangedEvent(this, ACCOUNT, MASTER, online = true))

    assertEquals(Duration.ofHours(14).seconds.toFloat(), valorOf().remainingSeconds)
  }

  @Test
  fun `a favour that ran out is not given again`() {
    online = emptyMap()
    favours.grant(listOf(MASTER), TOWN)

    now = now.plus(Duration.ofHours(25))
    online = mapOf(ACCOUNT to MASTER)
    favours.onPresenceChanged(MasterPresenceChangedEvent(this, ACCOUNT, MASTER, online = true))

    assertEquals(emptyList(), world.get(master, StatusEffects::class)!!.activeEffects)
  }

  private fun valorOf(): ActiveStatusEffect {
    return world.get(master, StatusEffects::class)!!.activeEffects.single { it.definitionId == StatusEffectId.VALOR_BLESSING.id }
  }

  private companion object {
    const val ACCOUNT = 8L
    const val MASTER = 80L
    const val TOWN = 3
  }
}
