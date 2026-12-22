package net.bestia.zone.master.skill

import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.skill.NoviceTreeClosedException
import net.bestia.zone.item.profession.ProfessionService
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.account.MasterNotFoundException
import net.bestia.zone.identity.ecs.Master as MasterComponent
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.battle.ecs.status.SkillPoints
import net.bestia.zone.ecs.core.World
import net.bestia.zone.persistence.EntityWriteBehind
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.skill.BasicSkillTooLowForTreeException
import net.bestia.zone.skill.NoSkillPointsAvailableException
import net.bestia.zone.skill.SkillMaxLevelReachedException
import net.bestia.zone.skill.SkillPrerequisiteNotMetException
import net.bestia.zone.skill.SkillSubTreeNotUnlockedException
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import net.bestia.zone.skill.MasterSkillsChangedEvent
import net.bestia.zone.skill.tree.MasterSkillTreeRegistry
import net.bestia.zone.skill.tree.SkillTreeNodeNotFoundException

/**
 * Spends a bestia master's unspent skill points to invest levels into nodes of the master skill
 * tree ([MasterSkillTreeRegistry]). The tree is a DAG: a node only becomes investable once all of
 * its [net.bestia.zone.skill.tree.MasterSkillPrerequisite] edges are satisfied at the required level.
 *
 * On the tick, against [KnownSkills] and [SkillPoints], which are the authority while the master is
 * online. The master's write-behind then saves the points and the learned levels in one transaction, so a
 * crash loses a spend together with what it bought, never one without the other.
 */
@Service
class MasterSkillTreeService(
  private val masterSkillTreeRegistry: MasterSkillTreeRegistry,
  private val writeBehind: EntityWriteBehind,
  private val accountTasks: AccountTaskExecutor,
  private val events: ApplicationEventPublisher,
  private val professions: ProfessionService,
  private val gameLog: GameLog = GameLog.SILENT,
) {

  /**
   * Applies every investment in [investments] in order: an earlier entry can satisfy the prerequisite of a
   * later one in the same request. The whole batch is checked before anything changes, so if any entry
   * cannot be applied (no points left, max level reached, prerequisite unmet, ...) nothing is.
   *
   * @return every skill that moved, with its new level
   */
  fun investSkillPoints(
    world: World,
    accountId: AccountId,
    entityId: EntityId,
    investments: List<SkillPointInvestment>
  ): Map<Long, Int> {
    val masterId = world.get(entityId, MasterComponent::class)?.masterId ?: throw MasterNotFoundException()
    val known = world.get(entityId, KnownSkills::class) ?: throw MasterNotFoundException()
    val points = world.get(entityId, SkillPoints::class) ?: throw MasterNotFoundException()

    val levels = HashMap(known.levels())
    val changed = LinkedHashMap<Long, Int>()
    var remaining = points.value

    for (investment in investments) {
      repeat(investment.amount) {
        if (remaining <= 0) {
          throw NoSkillPointsAvailableException(masterId)
        }

        val level = nextLevel(masterId, levels, investment.skillId)
        levels[investment.skillId] = level
        changed[investment.skillId] = level
        remaining -= 1
      }
    }

    if (changed.isEmpty()) return changed

    points.value = remaining
    commit(world, accountId, masterId, entityId, known, changed)

    return changed
  }

  /**
   * Takes every node to its max level without spending a point, for the GM's `/allskills`. Nothing is checked,
   * since every node at its max satisfies every gate by construction.
   *
   * @return every skill that moved, with its new level
   */
  fun grantAll(world: World, accountId: AccountId, entityId: EntityId): Map<Long, Int> {
    val masterId = world.get(entityId, MasterComponent::class)?.masterId ?: throw MasterNotFoundException()
    val known = world.get(entityId, KnownSkills::class) ?: throw MasterNotFoundException()

    val changed = LinkedHashMap<Long, Int>()
    for (node in masterSkillTreeRegistry.all()) {
      if (!node.autoLearned && known.levelOf(node.skillId) < node.maxLevel) {
        changed[node.skillId] = node.maxLevel
      }
    }

    if (changed.isEmpty()) return changed

    commit(world, accountId, masterId, entityId, known, changed)

    return changed
  }

  /**
   * Takes every node of the tree back to level 0 and returns its points, for a respec. Basic Skill and the Novice
   * tree too, so the master starts over from the first step.
   *
   * @return the points refunded
   */
  fun forgetAll(world: World, accountId: AccountId, entityId: EntityId): Int {
    val masterId = world.get(entityId, MasterComponent::class)?.masterId ?: throw MasterNotFoundException()
    val known = world.get(entityId, KnownSkills::class) ?: throw MasterNotFoundException()
    val points = world.get(entityId, SkillPoints::class) ?: throw MasterNotFoundException()

    val forgotten = investedLevels(known)
    if (forgotten.isEmpty()) return 0

    val refund = forgotten.values.sum()
    points.value += refund
    commit(world, accountId, masterId, entityId, known, forgotten.mapValues { 0 })

    return refund
  }

  /** Every tree node [known] holds above level 0. Order skills, essence tricks and bestia skills are not in it. */
  fun investedLevels(known: KnownSkills): Map<Long, Int> {
    return known.levels().filter { (skillId, level) -> level > 0 && masterSkillTreeRegistry.findBySkillId(skillId) != null }
  }

  private fun commit(
    world: World,
    accountId: AccountId,
    masterId: Long,
    entityId: EntityId,
    known: KnownSkills,
    changed: Map<Long, Int>
  ) {
    changed.forEach { (skillId, level) ->
      if (level == 0) known.forget(skillId) else known.learnOrUpdate(skillId, level)
      logLearned(masterId, skillId, level)
    }
    // Before the event below: its listener takes off gear by the professions this spend may have changed.
    professions.refresh(world, entityId)
    // A newly learned or levelled passive feeds the status recalc, so the effective values are now stale - the
    // bestias' too, for a passive that reaches them.
    world.add(entityId, IsStatusValueDirty)
    OwnedBestia.ownedBy(world, masterId).forEach { world.add(it.entityId, IsStatusValueDirty) }

    writeBehind.persist(world, listOf(entityId), withStatusEffects = false)
    // Off the tick: the listener takes off gear the master outgrew, and that reads the database.
    accountTasks.onIo(accountId) { events.publishEvent(MasterSkillsChangedEvent(this, masterId, entityId)) }
  }

  private fun logLearned(masterId: Long, skillId: Long, level: Int) {
    if (level == 0) return

    val isAtMax = masterSkillTreeRegistry.findBySkillId(skillId)?.maxLevel == level
    gameLog.record(
      GameEvent(
        GameEventKind.SKILL_LEARNED, masterId, subject = skillId.toString(), amount = level.toLong(),
        detail = GameEventKind.SKILL_AT_MAX.takeIf { isAtMax },
      )
    )
  }

  /**
   * Checks one more level of [skillId] against [levels], the master's levels as this batch has left them so
   * far, and returns the level it would reach.
   *
   * Basic Skill is read per level rather than once per batch, so one request can take it to 5 and then spend
   * into another tree - the same way an earlier entry can satisfy a later entry's prerequisite.
   */
  private fun nextLevel(masterId: Long, levels: Map<Long, Int>, skillId: Long): Int {
    val node = masterSkillTreeRegistry.findBySkillId(skillId)
      ?: throw SkillTreeNodeNotFoundException(skillId)
    // Learned by itself, and already at its only level once it can be had at all.
    if (node.autoLearned) throw SkillMaxLevelReachedException(skillId, node.maxLevel)

    // The Novice tree is the first steps; once a master has stepped into another tree it closes behind them.
    if (node.tree == MasterSkillTreeRegistry.NOVICE_TREE && hasInvestedOutsideNovice(levels)) {
      throw NoviceTreeClosedException(masterId)
    }

    if (node.tree != MasterSkillTreeRegistry.NOVICE_TREE) {
      // A tree without Basic Skill reads as level 0: failing open there would hand every tree to every novice.
      val basicSkillLevel = masterSkillTreeRegistry.basicSkillId?.let { levels[it] } ?: 0
      if (basicSkillLevel < TREE_UNLOCK_BASIC_SKILL_LEVEL) {
        throw BasicSkillTooLowForTreeException(
          masterId = masterId,
          tree = node.tree,
          requiredLevel = TREE_UNLOCK_BASIC_SKILL_LEVEL,
          currentLevel = basicSkillLevel
        )
      }
    }

    // Only gated when the tree has trunk skills to spend those points on first. A tree that is
    // nothing but sub-trees would otherwise have none of them reachable.
    if (node.subTree != null && hasTrunkSkills(node.tree)) {
      val treePoints = pointsInvestedInTree(levels, node.tree)
      if (treePoints < SUB_TREE_UNLOCK_THRESHOLD) {
        throw SkillSubTreeNotUnlockedException(node.subTree, node.tree, SUB_TREE_UNLOCK_THRESHOLD, treePoints)
      }
    }

    val currentLevel = levels[skillId] ?: 0
    if (currentLevel >= node.maxLevel) {
      throw SkillMaxLevelReachedException(skillId, node.maxLevel)
    }

    for (prerequisite in node.prerequisites) {
      val prerequisiteLevel = levels[prerequisite.prerequisiteSkillId] ?: 0

      if (prerequisiteLevel < prerequisite.requiredLevel) {
        throw SkillPrerequisiteNotMetException(
          skillIdentifier = node.identifier,
          prerequisiteSkillIdentifier = masterSkillTreeRegistry.findBySkillId(prerequisite.prerequisiteSkillId)
            ?.identifier ?: "#${prerequisite.prerequisiteSkillId}",
          requiredLevel = prerequisite.requiredLevel,
          currentLevel = prerequisiteLevel
        )
      }
    }

    return currentLevel + 1
  }

  /**
   * Sums invested levels across every node sharing [tree] - trunk skills and every sub-tree under
   * it both count, matching "spend at least 5 skill points into the Craftsman tree" rather than
   * "into the Craftsman trunk specifically."
   */
  private fun pointsInvestedInTree(levels: Map<Long, Int>, tree: String): Int {
    return levels.entries.sumOf { (skillId, level) ->
      if (masterSkillTreeRegistry.findBySkillId(skillId)?.tree == tree) level else 0
    }
  }

  private fun hasInvestedOutsideNovice(levels: Map<Long, Int>): Boolean {
    return levels.any { (skillId, level) ->
      level > 0 && masterSkillTreeRegistry.findBySkillId(skillId)?.tree != MasterSkillTreeRegistry.NOVICE_TREE
    }
  }

  private fun hasTrunkSkills(tree: String): Boolean {
    return masterSkillTreeRegistry.all().any { it.tree == tree && it.subTree == null }
  }

  companion object {

    /**
     * How far Basic Skill must be taken before any tree but Novice opens. Deliberately its own
     * constant rather than a reuse of [SUB_TREE_UNLOCK_THRESHOLD] or `BasicSkillGate.PARTY_RANK`:
     * three rules that happen to share a number today.
     */
    private const val TREE_UNLOCK_BASIC_SKILL_LEVEL = 5

    /** How many points must be spent anywhere in a tree before any of its sub-trees can be. */
    private const val SUB_TREE_UNLOCK_THRESHOLD = 5
  }
}
