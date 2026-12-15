package net.bestia.zone.questgen.offer

import net.bestia.worldgen.core.GenRng
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

/**
 * Which families of a town ask for their heirloom this week. A town has many, so it shows a few at a time and
 * others the next week. Weeks count in real days from the birth of the world.
 */
@Component
class HeirloomRotation(
  private val worldService: WorldService,
  private val config: QuestgenConfig,
  private val clock: Clock = Clock.systemUTC(),
) {

  /** The ids of the heirloom plans among [plans] whose families ask this week. */
  fun askingNow(plans: Collection<StoredQuestPlan>): Set<Long> {
    val week = Duration.between(worldService.record.createdAt, clock.instant()).toDays() / config.heirloomWeekDays

    return plans
      .filter { isHeirloom(it) }
      .groupBy { it.plan.seed.subject.index }
      .values
      .flatMap { town ->
        town.sortedBy { GenRng.hashUnit(worldService.record.seed, it.id, week, ROTATION_SALT) }.take(config.heirloomsPerTown)
      }
      .mapTo(HashSet()) { it.id }
  }

  companion object {
    private const val ROTATION_SALT = 0x524F5441L

    fun isHeirloom(stored: StoredQuestPlan): Boolean = stored.plan.seed.kind == QuestSeed.Kind.HEIRLOOM
  }
}
