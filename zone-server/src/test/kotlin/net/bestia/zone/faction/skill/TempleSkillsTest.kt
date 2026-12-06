package net.bestia.zone.faction.skill

import io.mockk.every
import io.mockk.mockk
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StackBehavior
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.casting.RecordingSkillWorld
import net.bestia.zone.casting.RitualBoost
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillContextFixture
import net.bestia.zone.casting.SkillStrategy
import net.bestia.zone.casting.TempleRite
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.faction.temple.Temple
import net.bestia.zone.faction.temple.TempleRegistry
import net.bestia.zone.faction.temple.TempleSites
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.persistence.AsyncJobExecutor
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Order skills cast at a temple, or that take a master to one: where each may be cast, and what it does once
 * it lands. What the temple then does is [net.bestia.zone.faction.temple.TempleServicesTest].
 */
class TempleSkillsTest {

  private val world = testWorld()
  private val temple = Temple(40L, Faction.ETERNITY, 4, Vec3L(100, 0, 0), 5L, Instant.EPOCH, Instant.EPOCH, standing = true)
  private var atTemple: Temple? = temple
  private var atCitadel: Temple? = null
  private val sites = mockk<TempleSites> {
    every { ownTempleAt(any(), any(), false) } answers { atTemple }
    every { ownTempleAt(any(), any(), true) } answers { atCitadel }
  }
  private val recording = RecordingSkillWorld()

  @Test
  fun `a temple rite needs a ritual's charge`() {
    val caster = world.createEntity { }

    for (rite in rites()) {
      assertEquals(OpError.FACTION_RITE_NEEDS_CHARGE, rite.checkCastStart(world, caster, 1))
    }
  }

  @Test
  fun `a temple rite is held at a temple of the caster's own Order`() {
    val caster = chargedCaster()
    atTemple = null

    for (rite in rites()) {
      assertEquals(OpError.TEMPLE_NOT_NEAR, rite.checkCastStart(world, caster, 1))
    }
  }

  @Test
  fun `with the charge, at its temple, each rite moves the mana its own way`() {
    val caster = chargedCaster()

    for (rite in rites()) {
      assertNull(rite.checkCastStart(world, caster, 1))
      assertTrue(rite.isCastPossible(charged()))
      rite.execute(charged())
    }

    assertEquals(listOf(TempleRite.FLUX, TempleRite.QUIET, TempleRite.COUNTERWEIGHT), recording.templeRites)
  }

  @Test
  fun `the charge spent at the start is asked for again when the rite resolves`() {
    for (rite in rites()) {
      assertFalse(rite.isCastPossible(SkillContextFixture.skillCtx(world = recording)))
    }
  }

  @Test
  fun `Read the Flux and Vigil are read at the Order's temple`() {
    val caster = world.createEntity { }
    val readings = listOf(FactionReadTheFlux(sites), FactionVigil(sites))

    readings.forEach { assertNull(it.checkCastStart(world, caster, 1)) }
    readings.forEach { it.execute(SkillContextFixture.skillCtx(world = recording)) }
    atTemple = null
    readings.forEach { assertEquals(OpError.TEMPLE_NOT_NEAR, it.checkCastStart(world, caster, 1)) }

    assertEquals(1, recording.fluxReadings)
    assertEquals(1, recording.vigils)
  }

  @Test
  fun `the World Gauge is read at the citadel only, True Hour anywhere`() {
    val caster = world.createEntity { }
    val gauge = FactionWorldGauge(sites)
    val trueHour = FactionTrueHour(sites)
    atTemple = null

    assertEquals(OpError.TEMPLE_NOT_NEAR, gauge.checkCastStart(world, caster, 1))
    assertNull(trueHour.checkCastStart(world, caster, 1))

    atCitadel = temple
    assertNull(gauge.checkCastStart(world, caster, 1))

    gauge.execute(SkillContextFixture.skillCtx(world = recording))
    trueHour.execute(SkillContextFixture.skillCtx(world = recording))
    assertEquals(2, recording.worldGauges)
  }

  @Test
  fun `Temple Road needs an Order and a temple of it still standing`() {
    val temples = TempleRegistry(mockk(relaxed = true), mockk<AsyncJobExecutor>(relaxed = true))
    val road = FactionTempleRoad(temples)
    val unsworn = world.createEntity { }
    val sworn = world.createEntity { id -> add(id, FactionMembership(Faction.ETERNITY)) }

    assertEquals(OpError.FACTION_NOT_SWORN, road.checkCastStart(world, unsworn, 1))
    assertEquals(OpError.TEMPLE_NONE, road.checkCastStart(world, sworn, 1))

    temples.put(temple.copy(faction = Faction.CHAOS))
    assertEquals(OpError.TEMPLE_NONE, road.checkCastStart(world, sworn, 1))

    temples.put(temple)
    assertNull(road.checkCastStart(world, sworn, 1))

    road.execute(SkillContextFixture.skillCtx(world = recording))
    assertEquals(1, recording.templeRoads)
  }

  @Test
  fun `Measure, Scent the Wound and Rally each call their own sense`() {
    listOf(FactionMeasure(), FactionScentTheWound(), FactionRally()).forEach {
      it.execute(SkillContextFixture.skillCtx(world = recording))
    }

    assertEquals(listOf(1, 1, 1), listOf(recording.manaMeasures, recording.woundScents, recording.rallies))
  }

  private fun rites(): List<SkillStrategy> {
    return listOf(FactionFluxRite(sites), FactionQuietRite(sites), FactionCounterweight(sites))
  }

  private fun chargedCaster() = world.createEntity { id ->
    add(id, StatusEffects().apply {
      applyEffect(StatusEffectId.RITUAL_CHARGE.id, StackBehavior.REFRESH_DURATION, 1, null, durationSeconds = 60.0, isSyncedToClient = false)
    })
  }

  /** A context carrying a ritual's charge, as the cast service builds one for a caster who holds it. */
  private fun charged(): SkillContext {
    val base = SkillContextFixture.skillCtx(world = recording)

    return SkillContext(
      battle = base.battle,
      world = recording,
      casterId = base.casterId,
      targetEntityId = null,
      targetPosition = null,
      skillId = base.skillId,
      skillLevel = 1,
      skill = base.skill,
      ritual = RitualBoost(potencyBonus = 10, successBonusPercent = 0),
    )
  }
}
