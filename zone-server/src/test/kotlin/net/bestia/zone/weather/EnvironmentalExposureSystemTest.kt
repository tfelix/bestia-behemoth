package net.bestia.zone.weather

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.world.mana.ManaTier
import net.bestia.zone.world.mana.ManaTiers
import net.bestia.worldgen.climate.Temperature
import net.bestia.worldgen.core.WorldConfig
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.status.StackBehavior
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.World
import net.bestia.zone.battle.ecs.status.Stamina
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.stream.ChunkService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EnvironmentalExposureSystemTest {

  private val exposure = EnvironmentalExposureSystem(
    weatherService = deepColdEverywhere(),
    chunkService = readyChunks(),
    config = ExposureConfig(),
    skillIds = mockk(relaxed = true),
    zoneConfig = WorldRulesConfig(tickRate = 20),
  )

  private val world = testWorld(systems = listOf(exposure))

  @Test
  fun `an exhausted traveller left in the cold freezes to death`() {
    val traveller = exhausted()

    exposeFor(periods = HEALTH)

    assertEquals(0, world.getOrThrow(traveller, Health::class).current)
    assertTrue(world.has(traveller, Dead::class), "frozen to 0 HP but never marked dead, so no death path runs")
  }

  @Test
  fun `and the cold does not kill the body a second time`() {
    val traveller = exhausted()
    exposeFor(periods = HEALTH)
    world.getOrThrow(traveller, Dead::class).resolved = true

    exposeFor(periods = 1)

    assertTrue(world.getOrThrow(traveller, Dead::class).resolved, "the death penalty would be charged again")
  }

  @Test
  fun `a bestia's warm fur keeps its master unhurt in a cold that would hurt them`() {
    val chilly = EnvironmentalExposureSystem(coldAt(-15.0), readyChunks(), ExposureConfig(), mockk(relaxed = true), WorldRulesConfig(tickRate = 20))
    val coldWorld = testWorld(systems = listOf(chilly))
    val warmed = coldWorld.exhausted(StatusEffectId.WARMED)
    val cooled = coldWorld.exhausted(StatusEffectId.COOLED)

    repeat(chilly.periodTicks.toInt()) { coldWorld.tick(DELTA) }

    assertEquals(HEALTH, coldWorld.getOrThrow(warmed, Health::class).current)
    assertTrue(coldWorld.getOrThrow(cooled, Health::class).current < HEALTH, "cooling must not help in the cold")
  }

  @Test
  fun `a roof keeps the storm's cold off and the open sky does not`() {
    val weather = coldAt(-15.0)
    every { weather.underRoofAt(any(), any(), any()) } returns WeatherAt(0, mockk(relaxed = true), Temperature(airCelsius = 15.0))
    val roofed = Vec3L(10, 10, 0)
    val sheltering = EnvironmentalExposureSystem(
      weather, readyChunks(), ExposureConfig(), mockk(relaxed = true), WorldRulesConfig(tickRate = 20),
      roofs = { it == roofed },
    )
    val stormWorld = testWorld(systems = listOf(sheltering))
    val underRoof = stormWorld.exhausted(at = roofed)
    val outside = stormWorld.exhausted(at = Vec3L(20, 10, 0))

    repeat(sheltering.periodTicks.toInt()) { stormWorld.tick(DELTA) }

    assertEquals(HEALTH, stormWorld.getOrThrow(underRoof, Health::class).current)
    assertTrue(stormWorld.getOrThrow(outside, Health::class).current < HEALTH, "the open sky must still bite")
  }

  @Test
  fun `a master in mana at the Sickness tier falls ill and a bestia beside them does not`() {
    val tiers = mockk<ManaTiers> { every { tierAt(any()) } returns ManaTier.SICKNESS }
    val statusEffects = mockk<StatusEffectService>(relaxed = true)
    val sickening = EnvironmentalExposureSystem(
      coldAt(15.0), readyChunks(), ExposureConfig(), mockk(relaxed = true), WorldRulesConfig(tickRate = 20),
      manaTiers = tiers, statusEffects = statusEffects,
    )
    val manaWorld = testWorld(systems = listOf(sickening))
    val master = manaWorld.exhausted().also { manaWorld.add(it, Master(masterId = 1, name = "Ada")) }
    val bestia = manaWorld.exhausted()

    repeat(sickening.periodTicks.toInt()) { manaWorld.tick(DELTA) }

    verify { statusEffects.applyEffect(any(), master, StatusEffectId.MANA_SICKNESS, 1) }
    verify(exactly = 0) { statusEffects.applyEffect(any(), bestia, StatusEffectId.MANA_SICKNESS, any()) }
  }

  @Test
  fun `a master on rotten land withers, harder on the worst of it, and a wild bestia beside them does not`() {
    var corruption = 0.6
    val statusEffects = mockk<StatusEffectService>(relaxed = true)
    val withering = EnvironmentalExposureSystem(
      coldAt(15.0), readyChunks(), ExposureConfig(), mockk(relaxed = true), WorldRulesConfig(tickRate = 20),
      statusEffects = statusEffects, corruption = { _, _ -> corruption },
    )
    val rotWorld = testWorld(systems = listOf(withering))
    val master = rotWorld.exhausted().also { rotWorld.add(it, Master(masterId = 1, name = "Ada")) }
    val wild = rotWorld.exhausted()

    repeat(withering.periodTicks.toInt()) { rotWorld.tick(DELTA) }
    corruption = 0.9
    repeat(withering.periodTicks.toInt()) { rotWorld.tick(DELTA) }

    verify { statusEffects.applyEffect(any(), master, StatusEffectId.WITHERING, 1) }
    verify { statusEffects.applyEffect(any(), master, StatusEffectId.WITHERING, 2) }
    verify(exactly = 0) { statusEffects.applyEffect(any(), wild, StatusEffectId.WITHERING, any()) }
  }

  private fun exhausted(): EntityId {
    return world.exhausted()
  }

  private fun World.exhausted(status: StatusEffectId? = null, at: Vec3L = Vec3L(10, 10, 0)): EntityId {
    return createEntity { id ->
      add(id, Position.fromVec3(at))
      add(id, Health(HEALTH, HEALTH))
      add(id, Stamina(current = 0, max = 10))
      status?.let {
        add(id, StatusEffects().apply {
          applyEffect(it.id, StackBehavior.REFRESH_DURATION, 1, null, durationSeconds = 600.0, isSyncedToClient = false)
        })
      }
    }
  }

  /** Each period weighs every entity exactly once. */
  private fun exposeFor(periods: Int) {
    repeat(periods * exposure.periodTicks.toInt()) {
      world.tick(DELTA)
    }
  }

  /** Far below the comfort band, whatever it is tuned to. */
  private fun deepColdEverywhere(): WeatherService {
    return coldAt(-40.0)
  }

  private fun coldAt(celsius: Double): WeatherService {
    val weather = mockk<WeatherService>()
    every { weather.at(any(), any(), any()) } returns WeatherAt(
      regionId = 0,
      state = mockk(relaxed = true),
      temperature = Temperature(airCelsius = celsius)
    )

    return weather
  }

  private fun readyChunks(): ChunkService {
    val chunks = mockk<ChunkService>()
    every { chunks.isReady } returns true
    every { chunks.config } returns WorldConfig(seed = 1L)

    return chunks
  }

  private companion object {
    /** Each period costs at least one point of health, so this many periods kill at any tuning. */
    const val HEALTH = 3
    const val DELTA = 0.05f
  }
}
