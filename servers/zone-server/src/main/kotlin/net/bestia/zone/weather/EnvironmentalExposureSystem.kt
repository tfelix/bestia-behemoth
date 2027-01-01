package net.bestia.zone.weather

import net.bestia.zone.battle.status.scripts.Camped
import net.bestia.zone.skill.OwnerSkills
import net.bestia.zone.battle.ecs.status.CombatStats
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.damage.DamageGate
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.battle.ecs.status.Nature
import net.bestia.zone.battle.ecs.status.Stamina
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.TickBuckets
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.movement.ecs.CoarseMovement
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.SkillIds
import net.bestia.zone.world.stream.ChunkCoords
import net.bestia.zone.world.stream.ChunkService
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.navigation.region.RegionGrid
import net.bestia.zone.structure.Roofs
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.mana.ManaTier
import net.bestia.zone.world.mana.ManaTiers
import net.bestia.worldgen.climate.WeatherKind
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.springframework.stereotype.Component as SpringComponent

/**
 * Exposure drains stamina, and only bites health once stamina is gone. That ordering is the whole difference
 * between a mechanic and a nuisance: a player crossing a cold pass is slowed and warned, and a player who
 * ignores it dies. Damage straight to health would make a blizzard an unavoidable tax on travel.
 *
 * ### Shelter, and the one weather that ignores it
 *
 * `LocalTemperature` damps the diurnal and weather terms under a roof (see [Roofs]), so a sheltered player simply
 * gets a milder temperature rather than a special case here. `WeatherKind.MANA_STORM` is exempt from that
 * damping at the source, which is what gives a roof a limit and `WEATHER_RESISTANCE` something to be for.
 */
@SpringComponent
class EnvironmentalExposureSystem(
  private val weatherService: WeatherService,
  private val chunkService: ChunkService,
  private val config: ExposureConfig,
  private val skillIds: SkillIds,
  zoneConfig: WorldRulesConfig,
  private val manaTiers: ManaTiers? = null,
  private val statusEffects: StatusEffectService? = null,
  private val corruption: CorruptionExposure? = null,
  private val roofs: Roofs? = null,
  private val speciesComfort: SpeciesComfort? = null,
  private val speciesTaste: SpeciesWeatherTaste? = null,
  private val water: RegionGrid? = null,
) : System {
  override val phase = Phase.UPKEEP

  /** Each entity is weighed once per interval, on a tick of its own, so the population never lands on one tick. */
  val periodTicks: Long = (config.intervalSeconds * zoneConfig.tickRate).toLong().coerceAtLeast(1)

  /** Resolved by identifier, because the id in `skills.yml` is content and this is code. */
  private val resistanceId: Long? get() = skillIds[SkillId.M_WEATHER_RESISTANCE]

  override val schedule: Schedule get() = Schedule.EveryTick

  override val reads: ComponentClassSet =
    // Nature: whether a species shrugs off the sickness or the cold it is handed, see StatusEffectService.isImmune.
    setOf(
      Position::class, StatusEffects::class, CombatStats::class, Master::class, EntityVisual::class, Nature::class,
      CoarseMovement::class,
    ) + OwnerSkills.READS + DamageGate.READS

  override val writes: ComponentClassSet =
    setOf(Stamina::class, Health::class, Dead::class, StatusEffects::class, IsStatusValueDirty::class)

  private val masterWindow = ComfortWindow(config.comfortLowCelsius, config.comfortHighCelsius)

  private var drained = 0L
  private var hurt = 0L

  override fun update(world: World, deltaTime: Float) {
    if (!config.enabled) return

    // Before anything touches the world: reading the config is what forces it to load, and generating a world
    // inside one tick is not a thing this system should be able to cause.
    if (!chunkService.isReady) return

    val worldConfig = chunkService.config

    world.query(Position::class, Stamina::class).each { entityId ->
      if (!TickBuckets.isDue(world.tickCount, entityId, periodTicks)) return@each

      // The weather is the second way health is lost, so it is the second place invulnerability is honoured.
      // Skipped whole rather than only at the health line: draining the stamina of something that cannot be
      // worn down is work with no reader.
      if (DamageGate.isImmune(world, entityId)) return@each

      val position = get<Position>()
      val stamina = get<Stamina>()

      catchManaSickness(world, entityId, position)
      catchWithering(world, entityId, position)

      // The entity's own altitude, not the terrain's under it, and the difference is the whole tick budget.
      // `GroundHeight` already put this entity on the ground, so asking `ChunkService.surfaceElevationAt` for
      // that ground again re-derives an answer the position already holds - and re-derives it the expensive
      // way: that call computes all 1 024 columns of a chunk on a cache miss, while this sweep visits every
      // entity with a position in whatever order the store holds them, so the hot-chunk cache thrashes and a
      // few hundred entities become a few hundred chunk-height computations back to back on `zone-tick`.
      // Measured at 1 634 ms against a 50 ms budget, which then reaches `MoveSystem` as a delta worth six
      // tiles and desyncs every walk in the zone. `ChunkNavWorldSource.place` dropped the same lookup for the
      // same reason.
      //
      // It is also the better number. What exposure wants is how high up the *entity* is, and for one on an
      // upper floor or down a shaft that is its own z rather than the column's surface.
      val ground = ChunkCoords.elevationOf(worldConfig, position.z)

      val weather = weatherService.at(position.x, position.y, ground)
      val air = weather.temperature.airCelsius

      // WEATHER_RESISTANCE **widens the band** rather than reducing the damage, and that distinction is the
      // whole design of the passive. A damage multiplier would let a resistant player stand in a blizzard
      // indefinitely at a slower rate; a wider band means the ice sheet is simply *comfortable* until it is
      // not, which is what "increased tolerance against high and low environment temperatures" says. It also
      // means the skill can never make a survivable place lethal by being retuned.
      // A master's bestias bear the weather as well as the master who learned it.
      val tolerance = resistanceId?.let { id ->
        OwnerSkills.levelOf(world, entityId, id) * config.tolerancePerResistanceLevel
      } ?: 0.0

      val values = world.get(entityId, CombatStats::class)?.values
      val stats = values?.attributes?.let { statToleranceOf(it.vitality, it.willpower) } ?: 0.0

      // A bestia's Warm Fur or Cooling Mist widens one side only: it helps in the cold or in the heat, not both.
      val effects = world.get(entityId, StatusEffects::class)
      val warmth = if (effects?.hasEffect(StatusEffectId.WARMED.id) == true) config.toleranceFromStatus else 0.0
      val coolness = if (effects?.hasEffect(StatusEffectId.COOLED.id) == true) config.toleranceFromStatus else 0.0
      // A Base Camp widens both sides; a good one (Lv.2+) keeps the storm out altogether.
      val camp = effects?.activeEffects?.firstOrNull { it.definitionId == StatusEffectId.CAMPED.id }
      if (camp != null && camp.level >= Camped.SHELTER_LEVEL) return@each
      soak(world, entityId, position, weather.state.kind)
      val camping = if (camp != null) Camped.TOLERANCE_CELSIUS else 0.0
      val speciesId = speciesIdOf(world, entityId)
      val window = baseWindowOf(speciesId).widenedBy(
        coldCelsius = stats + tolerance + warmth + camping,
        heatCelsius = stats + tolerance + coolness + camping,
      )
      // The roof is looked for only once the open air is too cold or too hot: most of the world needs no lookup.
      val felt = if (window.excessOf(air) > 0.0 && roofs?.isRoofedAt(position.toVec3L()) == true) {
        weatherService.underRoofAt(position.x, position.y, ground).temperature.airCelsius
      } else {
        air
      }
      val excess = window.excessOf(felt)
      feelWeather(world, entityId, speciesId, weather.state.kind, comfortable = excess <= 0.0, position)
      if (excess <= 0.0) return@each
      stamina.exposedAtTick = world.tickCount
      showDiscomfort(world, entityId, tooCold = felt < window.lowCelsius)

      // A wanderer's tune or a tough body loses less to the weather.
      val reduction = values?.staminaDrainReduction ?: 0
      val cost = (excess * config.staminaPerDegree * (100 - reduction.coerceIn(0, 100)) / 100).roundToInt().coerceAtLeast(1)

      if (stamina.current > 0) {
        stamina.current -= cost
        drained++
      } else {
        val health = world.get(entityId, Health::class) ?: return@each
        health.current -= (cost * config.healthShare).roundToInt().coerceAtLeast(1)
        hurt++

        // Not staged as `IncomingDamage`: the cold has no attacker to credit and should not start a combat timer.
        if (health.current == 0 && Dead.markOnce(world, entityId)) {
          LOG.trace { "$entityId died of exposure." }
        }
      }
    }
  }

  /**
   * Masters fall ill where mana runs at the Sickness tier; bestia do not, they are born from it. No roof or
   * camp helps. The illness lasts a while after leaving, so stepping out for a moment does not cure it.
   */
  private fun catchManaSickness(world: World, entityId: EntityId, position: Position) {
    val tiers = manaTiers ?: return
    if (!world.has(entityId, Master::class)) return
    if (tiers.tierAt(position.toVec3L()) < ManaTier.SICKNESS) return

    statusEffects?.applyEffect(world, entityId, StatusEffectId.MANA_SICKNESS, level = 1)
  }

  /**
   * Masters and their bestia wither on corrupted land, more on the worst of it. Wild bestia live there. No roof or camp
   * helps, as with the mana sickness.
   */
  private fun catchWithering(world: World, entityId: EntityId, position: Position) {
    val field = corruption ?: return
    if (!world.has(entityId, Master::class) && !world.has(entityId, OwnedBestia::class)) return
    val corrupted = field.corruptionAt(position.x.toDouble(), position.y.toDouble())
    if (corrupted < WITHERING_FROM) return

    val level = if (corrupted >= WITHERING_HARD_FROM) 2 else 1
    statusEffects?.applyEffect(world, entityId, StatusEffectId.WITHERING, level = level)
  }

  /** The buff-bar icon, for the bodies a player watches. Wild mobs have no buff bar. */
  private fun showDiscomfort(world: World, entityId: EntityId, tooCold: Boolean) {
    if (!world.has(entityId, Master::class) && !world.has(entityId, OwnedBestia::class)) return

    val effect = if (tooCold) StatusEffectId.FREEZING else StatusEffectId.OVERHEATING
    statusEffects?.applyEffect(world, entityId, effect, level = 1)
  }

  /**
   * Liked weather speeds an owned bestia's rest, but only while it is comfortable; disliked weather slows it. A roof
   * hides the weather, except a mana storm. Wild bestia rest by other rules, so only owned ones are weighed.
   */
  private fun feelWeather(
    world: World,
    entityId: EntityId,
    speciesId: Long?,
    kind: WeatherKind,
    comfortable: Boolean,
    position: Position,
  ) {
    if (!world.has(entityId, OwnedBestia::class)) return
    val taste = speciesId?.let { speciesTaste?.weatherTasteOf(it) } ?: return
    val mood = when {
      kind in taste.dislikes -> StatusEffectId.UNEASY
      kind in taste.likes && comfortable -> StatusEffectId.IN_ITS_ELEMENT
      else -> return
    }
    if (!kind.ignoresShelter && roofs?.isRoofedAt(position.toVec3L()) == true) return

    statusEffects?.applyEffect(world, entityId, mood, level = 1)
  }

  /** Rain soaks a body in the open, deep water any body. */
  private fun soak(world: World, entityId: EntityId, position: Position, kind: WeatherKind) {
    val at = position.toVec3L()
    val inRain = kind in SOAKING && roofs?.isRoofedAt(at) != true
    // The water lookup is the dearest step of this sweep, and most creatures are out of everybody's sight.
    if (!inRain && (world.has(entityId, CoarseMovement::class) || water?.isWaterAt(at) != true)) return

    statusEffects?.applyEffect(world, entityId, StatusEffectId.WET, level = 1)
  }

  private fun speciesIdOf(world: World, entityId: EntityId): Long? {
    return world.get(entityId, EntityVisual::class)?.takeIf { it.kind == VisualKind.BESTIA }?.id
  }

  /** A species' own window; a master's for a master and for a species without one. */
  private fun baseWindowOf(speciesId: Long?): ComfortWindow {
    return speciesId?.let { speciesComfort?.comfortWindowOf(it) } ?: masterWindow
  }

  /** For the counters to be visible without a debugger; a stuck zero is the shipped-dead signal. */
  fun counters(): Pair<Long, Long> = drained to hurt

  private companion object {
    private val LOG = KotlinLogging.logger { }

    /** How corrupted the land must be to wither, and to wither twice as hard. */
    const val WITHERING_FROM = 0.5
    const val WITHERING_HARD_FROM = 0.8

    /** The kinds that soak a body in the open. Snow and fog do not. */
    val SOAKING = setOf(WeatherKind.RAIN, WeatherKind.HEAVY_RAIN, WeatherKind.THUNDERSTORM, WeatherKind.TORNADO)

    /** The docs' `sqrt(VIT / 2 * WIL / 4) / 2` degrees on each side: about 2 at 10 and 10, about 18 at 100 and 100. */
    fun statToleranceOf(vitality: Int, willpower: Int): Double {
      return sqrt(vitality.coerceAtLeast(0) / 2.0 * willpower.coerceAtLeast(0) / 4.0) / 2.0
    }
  }
}
