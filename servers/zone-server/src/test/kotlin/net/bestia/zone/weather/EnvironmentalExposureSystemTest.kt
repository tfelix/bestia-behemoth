package net.bestia.zone.weather

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.battle.status.StatusValues
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.worldgen.climate.WeatherKind
import net.bestia.worldgen.climate.WeatherState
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
import net.bestia.zone.movement.ecs.CoarseMovement
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.navigation.region.RegionGrid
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
  fun `a snow species bears a cold that hurts a species without a window of its own`() {
    val chilly = EnvironmentalExposureSystem(
      coldAt(-15.0), readyChunks(), ExposureConfig(), mockk(relaxed = true), WorldRulesConfig(tickRate = 20),
      speciesComfort = { if (it == SNOW_SPECIES) ComfortWindow(-40.0, 5.0) else null },
    )
    val coldWorld = testWorld(systems = listOf(chilly))
    val snowBestia = coldWorld.exhausted().also { coldWorld.add(it, EntityVisual(VisualKind.BESTIA, SNOW_SPECIES)) }
    val plainBestia = coldWorld.exhausted().also { coldWorld.add(it, EntityVisual(VisualKind.BESTIA, PLAIN_SPECIES)) }

    repeat(chilly.periodTicks.toInt()) { coldWorld.tick(DELTA) }

    assertEquals(HEALTH, coldWorld.getOrThrow(snowBestia, Health::class).current)
    assertTrue(coldWorld.getOrThrow(plainBestia, Health::class).current < HEALTH, "no window must mean a master's")
  }

  @Test
  fun `a body with high VIT and WIL bears a cold that hurts an average one`() {
    val chilly = EnvironmentalExposureSystem(coldAt(-15.0), readyChunks(), ExposureConfig(), mockk(relaxed = true), WorldRulesConfig(tickRate = 20))
    val coldWorld = testWorld(systems = listOf(chilly))
    val tough = coldWorld.exhausted().also { coldWorld.add(it, statsOf(vitality = 100, willpower = 100)) }
    val average = coldWorld.exhausted().also { coldWorld.add(it, statsOf(vitality = 10, willpower = 10)) }

    repeat(chilly.periodTicks.toInt()) { coldWorld.tick(DELTA) }

    assertEquals(HEALTH, coldWorld.getOrThrow(tough, Health::class).current)
    assertTrue(coldWorld.getOrThrow(average, Health::class).current < HEALTH, "VIT and WIL 10 widen by about 2 degrees only")
  }

  @Test
  fun `a master shows freezing in the cold and overheating in the heat, and a wild bestia shows neither`() {
    for ((celsius, shown) in listOf(-15.0 to StatusEffectId.FREEZING, 45.0 to StatusEffectId.OVERHEATING)) {
      val statusEffects = mockk<StatusEffectService>(relaxed = true)
      val weighing = EnvironmentalExposureSystem(
        coldAt(celsius), readyChunks(), ExposureConfig(), mockk(relaxed = true), WorldRulesConfig(tickRate = 20),
        statusEffects = statusEffects,
      )
      val weatherWorld = testWorld(systems = listOf(weighing))
      val master = weatherWorld.exhausted().also { weatherWorld.add(it, Master(masterId = 1, name = "Ada")) }
      val wild = weatherWorld.exhausted()

      repeat(weighing.periodTicks.toInt()) { weatherWorld.tick(DELTA) }

      verify { statusEffects.applyEffect(any(), master, shown, 1) }
      verify(exactly = 0) { statusEffects.applyEffect(any(), wild, shown, any()) }
    }
  }

  @Test
  fun `an owned bestia is in its element in liked weather only while comfortable, and a wild one never`() {
    val statusEffects = mockk<StatusEffectService>(relaxed = true)
    val weighing = EnvironmentalExposureSystem(
      weatherOf(15.0, WeatherKind.RAIN), readyChunks(), ExposureConfig(), mockk(relaxed = true), WorldRulesConfig(tickRate = 20),
      statusEffects = statusEffects,
      speciesComfort = { if (it == SNOW_SPECIES) ComfortWindow(-40.0, 5.0) else ComfortWindow(-40.0, 40.0) },
      speciesTaste = { WeatherTaste(likes = setOf(WeatherKind.RAIN)) },
    )
    val rainWorld = testWorld(systems = listOf(weighing))
    val comfortable = rainWorld.ownedBestia(PLAIN_SPECIES)
    val tooWarm = rainWorld.ownedBestia(SNOW_SPECIES)
    val wild = rainWorld.exhausted().also { rainWorld.add(it, EntityVisual(VisualKind.BESTIA, PLAIN_SPECIES)) }

    repeat(weighing.periodTicks.toInt()) { rainWorld.tick(DELTA) }

    verify { statusEffects.applyEffect(any(), comfortable, StatusEffectId.IN_ITS_ELEMENT, 1) }
    verify(exactly = 0) { statusEffects.applyEffect(any(), tooWarm, StatusEffectId.IN_ITS_ELEMENT, any()) }
    verify(exactly = 0) { statusEffects.applyEffect(any(), wild, StatusEffectId.IN_ITS_ELEMENT, any()) }
  }

  @Test
  fun `a roof hides disliked weather, but not a mana storm`() {
    val roofed = Vec3L(10, 10, 0)
    for ((kind, felt) in listOf(WeatherKind.RAIN to false, WeatherKind.MANA_STORM to true)) {
      val statusEffects = mockk<StatusEffectService>(relaxed = true)
      val weighing = EnvironmentalExposureSystem(
        weatherOf(15.0, kind), readyChunks(), ExposureConfig(), mockk(relaxed = true), WorldRulesConfig(tickRate = 20),
        statusEffects = statusEffects, roofs = { it == roofed },
        speciesTaste = { WeatherTaste(dislikes = setOf(WeatherKind.RAIN, WeatherKind.MANA_STORM)) },
      )
      val weatherWorld = testWorld(systems = listOf(weighing))
      val underRoof = weatherWorld.ownedBestia(PLAIN_SPECIES, at = roofed)
      val outside = weatherWorld.ownedBestia(PLAIN_SPECIES, at = Vec3L(20, 10, 0))

      repeat(weighing.periodTicks.toInt()) { weatherWorld.tick(DELTA) }

      verify { statusEffects.applyEffect(any(), outside, StatusEffectId.UNEASY, 1) }
      verify(exactly = if (felt) 1 else 0) { statusEffects.applyEffect(any(), underRoof, StatusEffectId.UNEASY, 1) }
    }
  }

  @Test
  fun `rain soaks any body in the open and deep water any body, a roof and snow do not`() {
    val roofed = Vec3L(10, 10, 0)
    val pond = Vec3L(30, 10, 0)
    for ((kind, soaks) in listOf(WeatherKind.RAIN to true, WeatherKind.SNOW to false)) {
      val statusEffects = mockk<StatusEffectService>(relaxed = true)
      val weighing = EnvironmentalExposureSystem(
        weatherOf(15.0, kind), readyChunks(), ExposureConfig(), mockk(relaxed = true), WorldRulesConfig(tickRate = 20),
        statusEffects = statusEffects, roofs = { it == roofed },
        water = mockk { every { isWaterAt(any()) } answers { firstArg<Vec3L>() == pond } },
      )
      val weatherWorld = testWorld(systems = listOf(weighing))
      val underRoof = weatherWorld.exhausted(at = roofed)
      val outside = weatherWorld.exhausted(at = Vec3L(20, 10, 0))
      val swimmer = weatherWorld.exhausted(at = pond)

      repeat(weighing.periodTicks.toInt()) { weatherWorld.tick(DELTA) }

      verify(exactly = if (soaks) 1 else 0) { statusEffects.applyEffect(any(), outside, StatusEffectId.WET, 1) }
      verify(exactly = 0) { statusEffects.applyEffect(any(), underRoof, StatusEffectId.WET, any()) }
      verify { statusEffects.applyEffect(any(), swimmer, StatusEffectId.WET, 1) }
    }
  }

  @Test
  fun `the water under a creature nobody can see is looked up once somebody can`() {
    val statusEffects = mockk<StatusEffectService>(relaxed = true)
    val water = mockk<RegionGrid> { every { isWaterAt(any()) } returns true }
    val weighing = EnvironmentalExposureSystem(
      weatherOf(15.0, WeatherKind.CLEAR), readyChunks(), ExposureConfig(), mockk(relaxed = true),
      WorldRulesConfig(tickRate = 20), statusEffects = statusEffects, water = water,
    )
    val weatherWorld = testWorld(systems = listOf(weighing))
    val swimmer = weatherWorld.exhausted(at = Vec3L(30, 10, 0))
    weatherWorld.add(swimmer, CoarseMovement(everyTicks = 8))

    repeat(weighing.periodTicks.toInt()) { weatherWorld.tick(DELTA) }
    verify(exactly = 0) { water.isWaterAt(any()) }

    weatherWorld.remove(swimmer, CoarseMovement::class)
    repeat(weighing.periodTicks.toInt()) { weatherWorld.tick(DELTA) }
    verify { statusEffects.applyEffect(any(), swimmer, StatusEffectId.WET, 1) }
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

  private fun World.ownedBestia(speciesId: Long, at: Vec3L = Vec3L(10, 10, 0)): EntityId {
    return exhausted(at = at).also { id ->
      add(id, EntityVisual(VisualKind.BESTIA, speciesId))
      add(id, OwnedBestia(masterId = 1L, playerBestiaId = id))
    }
  }

  private fun statsOf(vitality: Int, willpower: Int): CombatStats {
    val values = StatusValues(
      strength = 0, vitality = vitality, intelligence = 0, agility = 0, willpower = willpower, dexterity = 0
    )

    return CombatStats(CombatValues.ofBase(level = 1, base = values))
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
    return weatherOf(celsius, WeatherKind.CLEAR)
  }

  private fun weatherOf(celsius: Double, kind: WeatherKind): WeatherService {
    val weather = mockk<WeatherService>()
    every { weather.at(any(), any(), any()) } returns WeatherAt(
      regionId = 0,
      state = mockk<WeatherState>(relaxed = true) { every { this@mockk.kind } returns kind },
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
    const val SNOW_SPECIES = 7L
    const val PLAIN_SPECIES = 8L
  }
}
