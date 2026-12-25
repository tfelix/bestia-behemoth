package net.bestia.zone.battle.ecs.exp

import net.bestia.zone.battle.ecs.level.MasterLevelObserver
import net.bestia.zone.battle.passive.scripts.ExpertTaming
import net.bestia.zone.skill.SkillIds
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.OwnerSkills
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.ecs.level.LevelUpExperienceCalculator
import net.bestia.zone.battle.ecs.level.LevelUpListener
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.battle.ecs.status.RefillVitals
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.SkillPoints
import net.bestia.zone.battle.ecs.status.StatusPoints
import net.bestia.zone.persistence.EntityWriteBehind
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component as SpringComponent

@SpringComponent
class GainExpSystem(
  private val levelUpExpCalc: LevelUpExperienceCalculator,
  private val writeBehind: EntityWriteBehind,
  private val levelUpListeners: List<LevelUpListener> = emptyList(),
  private val skillIds: SkillIds? = null,
  private val levelObservers: List<MasterLevelObserver> = emptyList(),
) : System {
  override val phase = Phase.ITEMS

  /** Resolved lazily: the catalogue is imported after this bean exists. */
  private val expertTamingId: Long? get() = skillIds?.get(SkillId.M_EXPERT_TAMING)

  override val reads: ComponentClassSet = OwnerSkills.READS + setOf(
    Master::class,
    Account::class,
    OwnedBestia::class,
    GainExp::class,
    CombatStats::class,
  ) + writeBehind.reads + levelObservers.flatMap { it.reads }

  override val writes: ComponentClassSet = setOf(
    Exp::class,
    Level::class,
    SkillPoints::class,
    StatusPoints::class,
    IsStatusValueDirty::class,
    RefillVitals::class
  )

  /** Masters with EXP that is not saved yet. */
  private val unsaved = LinkedHashSet<EntityId>()
  private var sinceSave = SAVE_EVERY_SECONDS

  override fun update(world: World, deltaTime: Float) {
    var anyLevelUp = false

    world.query(GainExp::class, Exp::class, Level::class).each { entityId ->
      val gainExpComp = get<GainExp>()
      val expComp = get<Exp>()
      val levelComp = get<Level>()
      val isMaster = world.has(entityId, Master::class)

      expComp.value += withExpGainBonus(world, entityId, withTamingBonus(world, entityId, gainExpComp.value))
      world.remove(entityId, GainExp::class)

      var leveledUp = false
      while (expComp.value >= expComp.requiredExpNextLevel) {
        expComp.value -= expComp.requiredExpNextLevel
        levelComp.inc()
        leveledUp = true
        expComp.requiredExpNextLevel = levelUpExpCalc.getRequiredExperience(levelComp.level)

        if (isMaster) {
          world.get(entityId, SkillPoints::class)?.let { skillPoints ->
            skillPoints.value += 1
          }
          // The docs' `effGain = 5 + floor(reachedLevel / 2)`: a level's worth of status points has to
          // keep up with an escalating effort value cost, so it grows with the level reached rather
          // than staying at a flat +1.
          // https://docs.bestia-game.net/docs/mechanics/combat/statusvalues/#effort-values
          world.get(entityId, StatusPoints::class)?.let { statusPoints ->
            statusPoints.value += 5 + levelComp.level / 2
          }
          levelObservers.forEach { it.onLevelReached(world, entityId, levelComp.level) }
        }

        LOG.debug { "$entityId got level up: ${levelComp.level} (next req. exp: ${expComp.requiredExpNextLevel})" }
      }

      // A higher level raises the formula-driven condition pools; flag a recalc so
      // StatusValueRecalcSystem rebuilds max HP/Mana/Stamina from the new level next tick, and
      // then fills HP and Mana to it.
      if (leveledUp) {
        world.add(entityId, IsStatusValueDirty)
        world.add(entityId, RefillVitals)
        announceLevelUp(world, entityId, isMaster)
        anyLevelUp = true
      }

      if (isMaster) {
        unsaved.add(entityId)
      }
    }

    sinceSave += deltaTime
    if (anyLevelUp || sinceSave >= SAVE_EVERY_SECONDS) {
      save(world)
    }
  }

  /** Each save writes the whole master, so a fight against many weak creatures must not cause one per kill. */
  private fun save(world: World) {
    val masters = unsaved.filter(world::isAlive)
    unsaved.clear()
    if (masters.isEmpty()) return

    sinceSave = 0f
    writeBehind.persist(world, masters, withStatusEffects = false)
  }

  /** A bestia learns faster under a master with Expert Taming: `+5%/lv` of what it gains. */
  private fun withTamingBonus(world: World, entityId: EntityId, gained: Int): Int {
    if (!world.has(entityId, OwnedBestia::class)) return gained
    val tamingLevel = expertTamingId?.let { OwnerSkills.levelOf(world, entityId, it) } ?: 0

    return gained * (100 + ExpertTaming.EXP_PERCENT_PER_LEVEL * tamingLevel) / 100
  }

  private fun withExpGainBonus(world: World, entityId: EntityId, gained: Int): Int {
    val percent = world.get(entityId, CombatStats::class)?.values?.expGainPercent ?: 0

    return gained * (100 + percent) / 100
  }

  private fun announceLevelUp(world: World, entityId: EntityId, isMaster: Boolean) {
    if (levelUpListeners.isEmpty()) {
      return
    }

    val accountId = world.get(entityId, Account::class)?.accountId ?: return
    val masterId = world.get(entityId, Master::class)?.masterId
      ?: world.get(entityId, OwnedBestia::class)?.masterId
      ?: return

    levelUpListeners.forEach { it.leveledUp(accountId, masterId, isMaster) }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }

    /** How much EXP a crash may cost. A logout saves the master at once. */
    private const val SAVE_EVERY_SECONDS = 5f
  }
}
