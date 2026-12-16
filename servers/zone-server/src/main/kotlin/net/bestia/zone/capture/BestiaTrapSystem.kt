package net.bestia.zone.capture

import net.bestia.zone.aoi.EntityAudience
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.aoi.AoiLayer
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.attack.ThreadLocalRandomSource
import net.bestia.zone.battle.damage.DamageGate
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.bestia.WildBestia
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.update
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.EventCreature
import net.bestia.zone.entity.observe.CatchObserver
import net.bestia.zone.entity.observe.KillFact
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.PersistedEntityDeletionQueue
import net.bestia.zone.persistence.Persistent
import net.bestia.zone.prop.ecs.construction.ConstructionSystem
import net.bestia.zone.respawn.ecs.RespawnSystem
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.SkillIds
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.spawn.ecs.DenMember
import net.bestia.zone.spawn.ecs.Spawner
import net.bestia.zone.util.EntityId
import net.bestia.zone.worldboss.FreedWorldBosses
import net.bestia.zone.worldboss.WorldBossFates
import net.bestia.zone.worldboss.WorldBossLairService
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component as SpringComponent
import java.util.Random

/**
 * Springs a [BestiaTrap] on the first wild bestia standing on its tile and rolls the catch. A bestia that broke free
 * is [StatusEffectId.TRAP_WARY] for a while, and no trap springs on it until that runs out.
 *
 * In the actions phase, which follows movement, so a creature is caught on the tick it steps in.
 */
@SpringComponent
class BestiaTrapSystem(
  private val entityAOIService: EntityAOIService,
  private val bestiaCatalogue: BestiaCatalogue,
  private val captureChanceCalculator: CaptureChanceCalculator,
  private val deletionQueue: PersistedEntityDeletionQueue,
  private val events: ApplicationEventPublisher,
  private val outMessageProcessor: OutMessageProcessor,
  private val skillIds: SkillIds,
  private val statusEffects: StatusEffectService,
  private val lairs: WorldBossLairService,
  private val freedBosses: FreedWorldBosses,
  private val fates: WorldBossFates,
  private val catchObservers: List<CatchObserver> = emptyList(),
  private val random: Random = ThreadLocalRandomSource,
) : System {

  override val phase = Phase.ACTIONS
  override val after = setOf(RespawnSystem::class, ConstructionSystem::class)
  override val schedule: Schedule = Schedule.EveryTick

  override val reads: ComponentClassSet = setOf(
    Position::class, EntityVisual::class, Health::class, CombatStats::class, KnownSkills::class, Persistent::class,
    Level::class, DenMember::class, EventCreature::class
  ) + WildBestia.READS + DamageGate.READS + WorldBossFates.READS + FreedWorldBosses.READS + EntityAudience.READS +
    catchObservers.flatMap { it.reads }

  /**
   * [TakenDamage] and [StatusEffects] are written on the creature that broke free, so it turns on the trapper. A
   * caught lair boss takes its lair's [Spawner] with it.
   */
  override val writes: ComponentClassSet = setOf(
    BestiaTrap::class, TakenDamage::class, StatusEffects::class, IsStatusValueDirty::class, Spawner::class
  )

  /** Resolved by identifier, because the id in `skills.yml` is content and this is code. */
  private val trappingSkillId: Long? get() = skillIds[SkillId.M_TRAPPING]
  private val beastfriendSkillId: Long? get() = skillIds[SkillId.M_BEASTFRIEND]

  private class Sprung(val trapId: EntityId, val trap: BestiaTrap, val at: Vec3L, val targetId: EntityId)

  override fun update(world: World, deltaTime: Float) {
    // Collected first: destroying inside the query would mutate what it is iterating.
    val expired = mutableListOf<EntityId>()
    val sprung = mutableListOf<Sprung>()

    world.query(BestiaTrap::class, Position::class).each { trapId ->
      val trap = get<BestiaTrap>()
      val at = get<Position>().toVec3L()

      trap.remainingSeconds -= deltaTime
      if (trap.remainingSeconds <= 0f) {
        expired.add(trapId)
        return@each
      }

      val target = wildBestiaOn(world, at) ?: return@each
      sprung.add(Sprung(trapId, trap, at, target))
    }

    expired.forEach { world.destroy(it) }

    if (sprung.isEmpty()) {
      return
    }

    // Deferred so the destroys and the TakenDamage below apply at once rather than being queued mid-iteration.
    world.defer {
      for (s in sprung) {
        if (!world.isAlive(s.trapId) || !isWildBestia(world, s.targetId)) continue
        resolve(world, s)
      }
    }
  }

  private fun resolve(world: World, s: Sprung) {
    val chance = chanceFor(world, s.trap, s.targetId)
    val caught = random.nextDouble() < chance

    LOG.debug { "Trap ${s.trapId} sprung on ${s.targetId} at ${s.at}: chance $chance, caught $caught" }

    // To who sees the creature, before the trap goes: the message names both.
    outMessageProcessor.sendToObserversOf(
      world,
      s.targetId,
      BestiaCaptureSMSG(s.trapId, s.targetId, s.trap.trapperEntityId, caught)
    )
    world.destroy(s.trapId)

    if (caught) {
      capture(world, s)
    } else {
      // No damage, only a timestamp: what the creature's retaliation reads is who touched it last.
      world.update(s.targetId, { TakenDamage() }) { it.addDamage(s.trap.trapperEntityId, 0) }
      statusEffects.applyEffect(world, s.targetId, StatusEffectId.TRAP_WARY, level = 1)
    }
  }

  /** The creature leaves the world here, on the tick, so it cannot spring a second trap. */
  private fun capture(world: World, s: Sprung) {
    val speciesId = world.getOrThrow(s.targetId, EntityVisual::class).id
    val level = levelOf(world, s.targetId, bestiaCatalogue.byId(speciesId))

    val den = world.get(s.targetId, DenMember::class)?.den
    val lair = den?.featureId?.takeIf(lairs::isLair)
    lair?.let { lairs.defeatedByPlayers(world, it, s.trap.ownerAccountId, by = s.trap.trapperEntityId, caught = true) }
    if (lair == null && freedBosses.isFreed(world, s.targetId)) {
      fates.defeated(world, speciesId, s.trap.trapperEntityId, caught = true)
    }
    reportCatch(world, s, speciesId, level, den?.featureId)

    // A den or ambient spawner notices the gap by itself; only the persisted row has to be told.
    if (world.has(s.targetId, Persistent::class)) {
      deletionQueue.enqueue(s.targetId)
    }
    world.destroy(s.targetId)

    LOG.info { "Master ${s.trap.masterId} caught bestia $speciesId (entity ${s.targetId}) at ${s.at}" }

    val denBringsItBack = den != null && lair == null
    events.publishEvent(
      BestiaCapturedEvent(s.trap.ownerAccountId, s.trap.masterId, speciesId, level, s.at, denBringsItBack)
    )
  }

  /**
   * The catch as a kill would be told, while the creature's damage list still exists. The trap counts as a hit of
   * the trapper, so a trapper who dealt no damage is still in the list.
   */
  private fun reportCatch(world: World, s: Sprung, speciesId: Long, level: Int, denFeatureId: Long?) {
    if (catchObservers.isEmpty()) return
    val shares = world.get(s.targetId, TakenDamage::class)?.damagePercentages().orEmpty()
    val withTrapper = if (s.trap.trapperEntityId in shares) shares else shares + (s.trap.trapperEntityId to TRAP_SHARE)
    val boss = bestiaCatalogue.byId(speciesId).let { it.boss || it.worldBoss }
    val catch = KillFact(
      speciesId, s.at, setOf(s.trap.trapperEntityId), level, boss, world.get(s.targetId, EventCreature::class),
      denFeatureId, withTrapper,
    )
    catchObservers.forEach { it.onCaught(world, catch) }
  }

  /** The creature's own rolled level; a wild one with none is the species' reference level. */
  private fun levelOf(world: World, targetId: EntityId, species: Bestia): Int {
    return world.get(targetId, Level::class)?.level ?: species.referenceLevel
  }

  private fun chanceFor(world: World, trap: BestiaTrap, targetId: EntityId): Double {
    val species = bestiaCatalogue.byId(world.getOrThrow(targetId, EntityVisual::class).id)
    val health = world.getOrThrow(targetId, Health::class)

    // A trapper who has logged out since setting it adds nothing but the trap itself.
    val trapper = world.get(trap.trapperEntityId, CombatStats::class)?.values
    val willpower = trapper?.attributes?.willpower ?: 0
    val trapperSkills = world.get(trap.trapperEntityId, KnownSkills::class)
    val trapping = trappingSkillId?.let { trapperSkills?.levelOf(it) } ?: 0
    val beastfriend = beastfriendSkillId?.let { trapperSkills?.levelOf(it) } ?: 0

    return captureChanceCalculator.chance(
      CaptureChanceCalculator.Input(
        tier = trap.tier,
        targetLevel = levelOf(world, targetId, species),
        targetHp = health.current,
        targetMaxHp = health.max,
        trapperWillpower = willpower,
        trappingLevel = trapping,
        beastfriendLevel = beastfriend,
        essencePoints = trapper?.catchChancePoints ?: 0,
        boss = species.boss || species.worldBoss,
      )
    )
  }

  private fun wildBestiaOn(world: World, at: Vec3L): EntityId? {
    // The trap stands at the height the client aimed at, not a server ground sample, so the cube allows a
    // couple of voxels either way; the x/y check below narrows it back to the trap's own tile.
    return entityAOIService.queryEntitiesInCube(at, HEIGHT_TOLERANCE * 2, AoiLayer.DYNAMIC_ONLY)
      .filter { id ->
        val pos = world.get(id, Position::class) ?: return@filter false
        // A catch ends the wild bestia, and only the node that simulates it can do that.
        if (world.isGhost(id)) return@filter false

        pos.x == at.x && pos.y == at.y && isWildBestia(world, id) && !isWary(world, id) && !isUntrappable(world, id)
      }
      .minOrNull()
  }

  private fun isWildBestia(world: World, id: EntityId): Boolean {
    return WildBestia.isWild(world, id) && !DamageGate.isImmune(world, id) && world.has(id, Health::class)
  }

  private fun isWary(world: World, id: EntityId): Boolean {
    return world.get(id, StatusEffects::class)?.hasEffect(StatusEffectId.TRAP_WARY.id) == true
  }

  /** The doomsday's creatures, the Withering's bestia and the Destroyer: no trap holds them. */
  private fun isUntrappable(world: World, id: EntityId): Boolean {
    val effects = world.get(id, StatusEffects::class) ?: return false
    return effects.hasEffect(StatusEffectId.CORRUPTED.id) || effects.hasEffect(StatusEffectId.DESTROYER.id)
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    const val HEIGHT_TOLERANCE = 2L

    /** What setting the trap weighs in a damage list: enough to be in it, too little to outweigh a real hit. */
    const val TRAP_SHARE = 0.001f
  }
}
