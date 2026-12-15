package net.bestia.zone.item

import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.config.WorkExpConfig
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.stat.ItemStatCatalog
import net.bestia.zone.util.EntityId
import net.bestia.zone.workexp.WorkExpService
import net.bestia.zone.workexp.WorkKind
import org.springframework.stereotype.Component
import kotlin.math.min

/**
 * The experience a master or a bestia earns for gathering: work, paid by its effort at the gathering pace and drawn
 * from the master's effort bank like a craft. See `bestia-docs/content/docs/mechanics/bestias/bestia.md`, Work
 * Experience.
 *
 * Picking a herb is one click, so what a unit is worth is a set effort rather than the time it took: a click a second
 * only empties the bank faster. A resource below the gatherer's level is worth less of it, in proportion.
 */
@Component
class GatheringExp(
  private val itemStats: ItemStatCatalog,
  private val workExp: WorkExpService,
  private val config: WorkExpConfig,
) {

  val reads: ComponentClassSet = workExp.reads + Level::class
  val writes: ComponentClassSet = workExp.writes

  /**
   * [amount] units of [itemId] collected, felled, picked or mined, each worth [secondsPerUnit] of effort, or the
   * configured effort of a unit.
   */
  fun award(
    world: World,
    gathererId: EntityId,
    itemId: Long,
    amount: Int,
    secondsPerUnit: Double? = null,
  ) {
    if (amount <= 0) return

    val effort = amount * (secondsPerUnit ?: config.gatheringSecondsPerUnit)
    awardEffort(world, gathererId, itemStats.itemLevelOf(itemId), effort)
  }

  /** Gathering whose effort the caller knows, such as a mined ore block or a landed catch. */
  fun awardEffort(world: World, gathererId: EntityId, resourceLevel: Int, effortSeconds: Double) {
    val level = world.get(gathererId, Level::class)?.level ?: return

    workExp.award(world, gathererId, effortSeconds * worthAt(resourceLevel, level), WorkKind.GATHERING)
  }

  companion object {
    /** A resource at or above the gatherer's level is worth all its effort, one below it its share of the level. */
    fun worthAt(resourceLevel: Int, gathererLevel: Int): Double {
      return min(1.0, (resourceLevel.coerceAtLeast(1) + LEVEL_OFFSET) / (gathererLevel.coerceAtLeast(1) + LEVEL_OFFSET))
    }

    /** Keeps the first levels from paying a level-1 herb as a fifth of a level-5 one. */
    private const val LEVEL_OFFSET = 5.0
  }
}
