package net.bestia.zone.master.skill

import net.bestia.zone.casting.SkillExecutionService
import net.bestia.zone.casting.SkillLevelCostTable
import net.bestia.zone.casting.essence.LearnedTricks
import net.bestia.zone.battle.potency.PotencyCalculator
import net.bestia.zone.battle.potency.Potency
import net.bestia.zone.bestia.BestiaSkillLevel
import net.bestia.zone.account.persistence.LearnedSkillRepository
import net.bestia.zone.account.persistence.PlayerBestiaRepository
import net.bestia.zone.account.persistence.findByIdOrThrow
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.EntityNotOwnedSessionException
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * Resolves the skill list of an account's active entity: the master's tree, or a bestia's species table (with inherited
 * attacks) merged with its custom skills. Not part of the ECS dirty-sync pipeline, since the merged shape isn't backed by a single
 * component, so whoever changes the skills pushes the result itself.
 */
@Service
class SkillListService(
  private val connectionInfoService: ConnectionInfoService,
  private val playerBestiaRepository: PlayerBestiaRepository,
  private val learnedSkillRepository: LearnedSkillRepository,
  private val masterSkillListBuilder: MasterSkillListBuilder,
  private val world: WorldView,
  private val potency: PotencyCalculator,
  private val skills: SkillExecutionService,
  private val learnedTricks: LearnedTricks,
  private val levelCosts: SkillLevelCostTable? = null,
) {

  @Transactional(readOnly = true)
  fun entriesFor(accountId: AccountId, activeEntityId: EntityId): List<SkillListSMSG.SkillListEntry> {
    val masterEntityId = connectionInfoService.getSelectedMasterEntityId(accountId)

    val entries = if (activeEntityId == masterEntityId) {
      world.read { masterSkillListBuilder.entriesFor(this, masterEntityId) }
    } else {
      bestiaEntries(accountId, connectionInfoService.getMasterId(accountId), activeEntityId)
    }

    return withPotencyBands(activeEntityId, entries)
  }

  /** The caster sees how strong each learned skill casts now, as a band, see the spell potency page. */
  private fun withPotencyBands(
    casterId: EntityId,
    entries: List<SkillListSMSG.SkillListEntry>
  ): List<SkillListSMSG.SkillListEntry> {
    return world.read {
      entries.map { entry ->
        val skill = skills.skillOf(entry.skillId)
        if (entry.level <= 0 || skill == null) return@map entry

        val band = Potency.band(potency.castPotency(this, casterId, skill, entry.level))
        entry.copy(potencyBand = band.ordinal + 1)
      }
    }
  }

  /**
   * A bestia's regular catalog is its species' fixed, level-gated skill table; on top of that it may have
   * individually learned custom skills (item-taught, or a GM's `/allskills`).
   */
  private fun bestiaEntries(
    accountId: AccountId,
    masterId: Long,
    activeEntityId: EntityId
  ): List<SkillListSMSG.SkillListEntry> {
    val ownedEntities = connectionInfoService.getOwnedEntitiesByMaster(accountId, masterId)
    val playerBestiaId = ownedEntities.firstOrNull { it.entityId == activeEntityId }?.playerBestiaId
      ?: throw EntityNotOwnedSessionException(accountId, activeEntityId)

    val playerBestia = playerBestiaRepository.findByIdOrThrow(playerBestiaId)
    val customLevels = learnedSkillRepository.findAllByPlayerBestiaId(playerBestiaId)
      .associate { it.skill.id to it.level }

    // A custom row teaches a species skill ahead of its level, so the two sources are merged, not either/or.
    val fixedEntries = playerBestia.attackLearnLevels().map { (skillId, learnLevel) ->
      val levelByTable = if (playerBestia.level >= learnLevel) BestiaSkillLevel.forLearnLevel(learnLevel) else 0

      SkillListSMSG.SkillListEntry(
        skillId = skillId,
        level = maxOf(levelByTable, customLevels[skillId] ?: 0),
      )
    }
    val fixedSkillIds = fixedEntries.map { it.skillId }.toSet()

    val customEntries = customLevels
      .filterKeys { it !in fixedSkillIds }
      .map { (skillId, level) -> SkillListSMSG.SkillListEntry(skillId = skillId, level = level) }

    val entries = fixedEntries + customEntries + trickEntries(activeEntityId, fixedEntries + customEntries)

    return entries.map(::withLevelCosts)
  }

  /** A Bestia cannot raise a skill itself, so it gets the costs up to the level it holds. */
  private fun withLevelCosts(entry: SkillListSMSG.SkillListEntry): SkillListSMSG.SkillListEntry {
    val costs = levelCosts?.of(entry.skillId, entry.level).orEmpty()

    return if (costs.isEmpty()) entry else entry.copy(levelCosts = costs)
  }

  /** The attacks its gear lends it, as the master's list shows them, leaving out those it learned itself. */
  private fun trickEntries(
    bestiaId: EntityId,
    own: List<SkillListSMSG.SkillListEntry>
  ): List<SkillListSMSG.SkillListEntry> {
    val learned = own.filter { it.level > 0 }.map { it.skillId }.toSet()

    return world.read { learnedTricks.of(this, bestiaId) }
      .filter { it !in learned }
      .map { SkillListSMSG.SkillListEntry(it, LearnedTricks.SKILL_LEVEL, fromEssence = true) }
  }
}
