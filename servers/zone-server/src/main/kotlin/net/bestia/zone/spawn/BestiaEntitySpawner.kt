package net.bestia.zone.spawn

import net.bestia.zone.movement.ecs.Facing
import net.bestia.zone.ai.domain.bestia.SkillAttack
import net.bestia.zone.bestia.BestiaSkillLevel
import net.bestia.zone.entity.GameMetrics
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.ecs.AiAgentFactory
import net.bestia.zone.ai.ecs.Leash
import net.bestia.zone.ai.profile.AiProfileRegistry
import net.bestia.zone.battle.NaturalArmor
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.battle.status.CombatValuesPool
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.navigation.MovementCapability
import net.bestia.zone.navigation.profile.MovementProfileRegistry
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.battle.ecs.status.Nature
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.battle.ecs.status.Stamina
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.movement.ecs.Speed
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.entity.ecs.Animation
import net.bestia.zone.entity.ecs.Living
import net.bestia.zone.persistence.Persistent
import net.bestia.zone.spawn.ecs.DenMember
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.mana.ManaTier
import net.bestia.zone.ecs.core.Component
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import org.springframework.stereotype.Component as SpringComponent
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.bestia.BestiaCatalogue
import kotlin.random.Random

@SpringComponent
class BestiaEntitySpawner(
  private val bestiaCatalogue: BestiaCatalogue,
  private val aiProfileRegistry: AiProfileRegistry,
  private val aiAgentFactory: AiAgentFactory,
  private val movementProfileRegistry: MovementProfileRegistry,
  private val statusEffectService: StatusEffectService,
  private val combatValuesPool: CombatValuesPool,
  private val metrics: GameMetrics = GameMetrics(),
  private val levelScaling: MobLevelScaling = MobLevelScaling(),
  private val random: Random = Random.Default,
) {

  /**
   * @param den which den this creature belongs to, or null for one nothing owns - a `/spawn`ed mob, or a
   *   rehydrated one whose row predates den ownership. Taken here rather than added by the caller
   *   afterwards because `SpawnerSystem` calls this mid-tick, where `World.add` is *deferred* to the end of
   *   the tick; going through `configure` puts it on inside the same `createEntity` lock, atomically, and
   *   gives rehydration the identical entry point.
   * @param persistent whether this creature should survive a restart. Defaults to true for a `/spawn`ed or
   *   rehydrated creature, which nothing would bring back otherwise. False is for a population something
   *   rebuilds anyway, or one dense enough that rows would be a liability - a den's pack, see `Persistent`,
   *   and `AreaEffectSpawner` for the same decision made about spell effects.
   * @param homePosition where this creature's AI should consider home, when that is not where it is being
   *   put. A townsperson stepping out of a shop at noon lives in a house on the other side of town, and its
   *   home-range goals are about the house. Defaults to [pos], which is what a den's pack wants.
   * @param aiMemory a blackboard to build the agent on, for a caller with facts about this *individual* that
   *   the archetype cannot carry - which occupation a townsperson holds, where their post is. Given here
   *   rather than written afterwards because `World.add` is deferred mid-tick, so the component may not be
   *   readable when this returns, and because the agent's resting window is decided from it at construction.
   * @param visual what the client is told to draw, or null for the species body [bestiaId] names. A
   *   townsperson overrides it: they share this archetype's behaviour but not its appearance, which is an
   *   individual's. Taken here for [aiMemory]'s reason - a component swapped in afterwards is deferred to
   *   the end of the tick, so a watching client would see the species body and then a correction.
   * @param level this individual's level, or null to roll one from the species' range. A caller passes one to give
   *   back a creature it already knows the level of - a rehydrated row, a released catch - which a re-roll would
   *   change.
   */
  fun spawnMob(
    world: World,
    bestiaId: Long,
    pos: Vec3L,
    entityId: EntityId? = null,
    den: DenMember? = null,
    persistent: Boolean = true,
    aiMemory: Blackboard? = null,
    homePosition: Vec3L? = null,
    visual: Component? = null,
    level: Int? = null,
    manaTier: ManaTier = ManaTier.CALM,
    corrupted: Boolean = false,
  ): EntityId {
    LOG.debug { "Spawning mob bestia $bestiaId on $pos" }

    val bestia = bestiaCatalogue.byId(bestiaId)
    val mobLevel = (level ?: LevelRoll.roll(bestia, random)) + manaTier.denLevelBonus
    val health = levelScaling.health(mobLevel, bestia)
    val mana = levelScaling.mana(mobLevel, bestia)

    val configure: World.(EntityId) -> Unit = { id ->
      add(id, Position.fromVec3(pos))
      add(id, Facing())
      add(id, Living)
      add(id, visual ?: EntityVisual(VisualKind.BESTIA, bestiaId))
      add(id, Health(health, health))
      // The authored pool, like health. Without one a cast costs nothing, because the mana check lets an
      // entity with no Mana through.
      add(id, Mana(mana, mana))
      // Its own level, which ATK, MATK, HIT, FLEE and the defences all read. Without it a fight reads a
      // mob as level 1. No Exp goes with it, so a mob never levels up.
      add(id, Level(mobLevel))
      add(id, Stamina(current = 10, max = 10))
      add(id, Speed(bestia.moveSpeed))
      add(
        id,
        Nature(
          bestia.element, bestia.size, bestia.attackPower, statusImmunitiesOf(bestia),
          kind = bestia.kind, boss = bestia.boss, weight = bestia.weight, leavesBlood = bestia.leavesBlood
        )
      )
      val skills = learnedSkills(bestia, mobLevel)
      if (skills.isNotEmpty()) add(id, KnownSkills(skills))
      // Deliberately no FormulaDrivenVitals marker, which is what keeps the authored Bestia.health above
      // from being overwritten by the player pool formula on the next StatusValueRecalcSystem pass.
      //
      // One block shared by every creature of the species that is not under an effect, instead of per-creature
      // attribute components a creature has no client to send.
      add(
        id,
        CombatStats(
          combatValuesPool.share(
            CombatValues.ofBase(
              level = mobLevel,
              base = levelScaling.attributes(mobLevel, bestia),
              armor = NaturalArmor.of(bestia.kind, mobLevel, bestia.boss),
            )
          )
        )
      )
      if (persistent) add(id, Persistent)
      if (bestia.boss && den != null) add(id, Leash())
      if (bestia.nonCombatant) statusEffectService.applyEffect(this, id, StatusEffectId.INVULNERABLE, level = 1)
      if (manaTier.breedsManaTouched) statusEffectService.applyEffect(this, id, StatusEffectId.MANA_TOUCHED, level = 1)
      if (corrupted) statusEffectService.applyEffect(this, id, StatusEffectId.CORRUPTED, level = 1)
      // Only when a den made it. Absence is what marks a creature nothing owns; see DenMember.
      den?.let { add(id, it) }

      // What the creature's body is doing, kept in step by the AI act stage and synced to everyone in range.
      // Unconditional like the movement capability below: a mob with no AI still renders, and IDLE is the
      // honest answer for one that never decides anything.
      add(id, Animation())

      // Unconditional, unlike the AI: a creature with no behaviour still gets walked about by whatever pushes
      // it, and the pathfinder has to know how it moves. `getOrDefault` covers the null and the typo alike.
      add(id, MovementCapability(movementProfileRegistry.getOrDefault(bestia.movementProfile).identifier))

      attachAi(id, bestia, mobLevel, homePosition ?: pos, aiMemory)
    }

    metrics.mobSpawned()

    // Rehydrated mobs keep their persisted id; freshly spawned ones get a new one.
    return if (entityId != null) world.createEntity(entityId, configure) else world.createEntity(configure)
  }

  /**
   * Like an owned bestia, a wild one knows its learnset up to its level, each skill at the level it was learned
   * with. See `PlayerBestiaEntitySpawner`.
   */
  private fun statusImmunitiesOf(bestia: Bestia): Set<StatusEffectId> {
    return bestia.statusImmunities.split(",").filter { it.isNotBlank() }.map { StatusEffectId.valueOf(it) }.toSet()
  }

  private fun learnedSkills(bestia: Bestia, level: Int): MutableMap<Long, Int> = bestiaCatalogue.learnsetUpTo(bestia.id, level)
    .associate { it.skillId to BestiaSkillLevel.forLearnLevel(it.requiredLevel) }
    .toMutableMap()

  /**
   * Attaches AI to a freshly spawned mob when its bestia declares an AI archetype. The [AiAgent] does not
   * implement `Dirtyable`, which is what keeps AI internals off the wire. [spawnPosition] becomes the home
   * position it wanders around and returns to.
   *
   * Its default attack is not a catalogued skill and needs no [KnownSkills] entry. It fights with the learnset
   * skills marked active, and with whatever its AI profile lists if that is in its learnset, see [learnedSkills].
   */
  private fun World.attachAi(id: EntityId, bestia: Bestia, level: Int, spawnPosition: Vec3L, memory: Blackboard?) {
    val profileId = bestia.aiProfile ?: return

    val profile = aiProfileRegistry.get(profileId)
    if (profile == null) {
      LOG.warn { "Bestia ${bestia.identifier} references unknown AI profile '$profileId', spawning without AI" }
      return
    }

    add(
      id,
      aiAgentFactory.create(
        profile.withSkillAttacks(activeSkillAttacks(bestia, level)),
        bestia.defaultAttack,
        bestia.aspd,
        homePosition = spawnPosition,
        memory = memory ?: Blackboard()
      )
    )
  }

  private fun activeSkillAttacks(bestia: Bestia, level: Int): List<SkillAttack> {
    return bestiaCatalogue.learnsetUpTo(bestia.id, level)
      .filter { it.active }
      .map { SkillAttack(id = "skill-${it.skillId}", range = it.reach, skillId = it.skillId) }
  }

  fun spawnMob(
    world: World,
    identifier: String,
    pos: Vec3L,
  ): EntityId {
    val bestia = bestiaCatalogue.byIdentifier(identifier)

    return spawnMob(
      world,
      bestiaId = bestia.id,
      pos,
    )
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
