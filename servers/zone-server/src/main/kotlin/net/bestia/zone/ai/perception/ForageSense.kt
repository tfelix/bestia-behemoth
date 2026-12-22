package net.bestia.zone.ai.perception

import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.VegetationMemory
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.geometry.Vec3L
import org.springframework.stereotype.Component

/**
 * Remembers the grazeable ground a creature walks over, so that it has somewhere to eat once it is hungry.
 *
 * Only the tile under its feet is sampled: [BiomeForageGround] describes whole country rather than clumps of grass,
 * so a sweep over everything in sight would find food on nearly every tile.
 */
@Component
class ForageSense(
  private val ground: ForageGround,
) : Sense {

  override val name = "forage"

  /** Slower than sight, because what the ground is made of does not change. */
  override val intervalSeconds = 2f

  override fun sense(context: SenseContext) {
    if (!grazes(context.agent)) return

    val here = context.position
    val known = context.recall(BestiaDomain.KNOWN_VEGETATION).orEmpty()

    // Before the biome lookup, so an animal on ground it already knows costs only a few distance comparisons.
    if (known.any { it.position.distance(here) <= MIN_SPACING }) return
    if (!ground.isGrazeable(here)) return

    val nearest = known.sortedBy { it.position.distance(here) }.take(MAX_REMEMBERED - 1)
    context.remember(BestiaDomain.KNOWN_VEGETATION, nearest + VegetationMemory(here, System.currentTimeMillis()))
  }

  /** Townsfolk and bestias at work never graze, and a list for each of them would only cost memory. */
  private fun grazes(agent: AiAgent): Boolean {
    return agent.goals.any { it.name == BestiaDomain.Goals.EAT_VEGETATION.name }
  }

  companion object {
    /** How far apart remembered spots are kept, in tiles, so that they are different places to walk to. */
    private const val MIN_SPACING = 6L

    /**
     * Spots one creature remembers. Every grazer in the world holds its own list, so it is short. Nothing expires:
     * a new spot takes the place of the farthest one.
     */
    const val MAX_REMEMBERED = 4
  }
}
