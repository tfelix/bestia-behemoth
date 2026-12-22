package net.bestia.zone.casting

import net.bestia.zone.skill.persistence.Skill
import net.bestia.zone.skill.persistence.SkillRepository
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * The cost of each level of a skill, as the skill list shows it to the player: the script's [SkillStrategy.costOf],
 * so the Skills window reads the very numbers a cast is charged.
 *
 * Only a skill whose script prices some level differently from `skills.yml` gets a table, or one that hits around its
 * caster; for every other one the client's Attack DB, synced from that file, is already right.
 */
@Component
class SkillLevelCostTable(
  private val skillRepository: SkillRepository,
  /** `@Lazy`, because the scripts reach `FactionService` through `FactionCounterweight`, and it pushes skill lists. */
  @Lazy private val strategies: SkillStrategyFactory,
) {

  private val castable = ConcurrentHashMap<Long, Pair<Skill, SkillStrategy>>()

  /** Reads the catalogue once at boot, after the importer, so a skill list built on the tick never queries it. */
  fun warmUp() {
    skillRepository.findAll()
      .filter { strategies.isCastable(it) }
      .forEach { castable[it.id] = it to strategies.getSkillStrategy(it) }
  }

  /** Levels 1 to [maxLevel] of [skillId], or empty when the client's Attack DB already says it all. */
  fun of(skillId: Long, maxLevel: Int): List<SkillLevelCost> {
    val (skill, strategy) = castable[skillId] ?: return emptyList()
    val table = (1..maxOf(1, maxLevel)).map { strategy.costOf(skill, it) }
    val catalogue = SkillLevelCost.of(skill)
    val isKnownToClient = table.all { it == catalogue } && catalogue.area?.aroundCaster != true

    return if (isKnownToClient) emptyList() else table
  }
}
