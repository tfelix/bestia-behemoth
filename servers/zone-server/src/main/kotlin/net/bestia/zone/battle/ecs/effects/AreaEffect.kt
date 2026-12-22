package net.bestia.zone.battle.ecs.effects

import net.bestia.zone.battle.Element
import net.bestia.zone.battle.ElementModifier
import net.bestia.zone.ecs.core.Component
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import kotlin.math.roundToInt

/**
 * A patch of ground that hurts whatever stands in it, on its own cadence and for its own number of
 * ticks. Lives on a short-lived entity of its own, which [AreaEffectSystem] destroys once the last
 * tick has landed.
 *
 * ### Why a tick count rather than a remaining duration
 *
 * The obvious shape is `remainingSeconds`, decremented alongside a tick accumulator. It makes the
 * number of ticks depend on frame pacing: with a 1.2s interval over 9.6s, real deltas accumulating to
 * 9.599 expire the effect one tick short, and to 9.601 land the last tick with 1.2s still nominally
 * left. Counting ticks instead makes "eight ticks of damage" exactly true however the frames fall,
 * and the duration is simply what those eight ticks take.
 *
 * Not `Dirtyable`: the client learns the patch exists from the entity's
 * [net.bestia.zone.entity.ecs.EntityVisual] and needs none of the numbers below.
 */
data class AreaEffect(
  /** Credited with every tick, so kills and threat land on whoever cast the skill. */
  val casterId: EntityId,

  val skillId: Long,
  val skillLevel: Int,

  /**
   * Half the edge of the affected cube, in tiles: a radius of 1 covers the 3x3 the caster aimed at.
   * See [AreaEffectSystem] for why this is not a distance test.
   */
  /**
   * Half the cube's edge. **Mutable**, because a spreading grass fire resizes the effect covering it rather
   * than replacing it - re-spawning would broadcast an entity appearing every second.
   */
  var radiusTiles: Long,

  val damagePerTick: Int,

  /** How many blows a tick's damage is the sum of, see [net.bestia.zone.battle.damage.Damage.hits]. */
  val hitsPerTick: Int = 1,

  val tickIntervalSeconds: Float,
  var remainingTicks: Int,
  var sinceLastTick: Float = 0f,

  /** Only items on the ground weigh it so far. A creature takes the same damage whatever the element. */
  val element: Element = Element.NORMAL,

  /** Null for an effect that covers its whole cube. */
  val footprint: AreaFootprint? = null,

  /** Stamped by [AreaEffectSpawner], so the damage gate still knows whose effect this is once the caster is gone. */
  val casterAccountId: AccountId? = null,

  val mechanics: AreaMechanics = AreaMechanics.NONE,

  /** The Potency of the cast that left it, for a zone that blocks other spells, see [AreaMechanics.blocksGroundSpells]. */
  val potency: Int = 0,
) : Component {

  /** What is left of [AreaMechanics.absorbsHits]. */
  var hitsLeft: Int = mechanics.absorbsHits

  /** The part of a tile the area has drifted but not yet moved, see [AreaMechanics.driftX]. */
  var driftCarryX: Float = 0f
  var driftCarryY: Float = 0f

  init {
    require(radiusTiles >= 0) { "radiusTiles must be >= 0" }
    require(tickIntervalSeconds > 0f) { "tickIntervalSeconds must be > 0" }
    require(remainingTicks > 0) { "an area effect with no ticks left would never do anything" }
    // A tick dealing nothing would show a "0" on the client; only a ward or a healing zone may, and it shows none.
    require(damagePerTick >= 1 || (damagePerTick == 0 && mechanics != AreaMechanics.NONE)) {
      "damagePerTick must be at least 1, or 0 for an area that only carries mechanics"
    }
    require(ElementModifier.isLegalAttackElement(element)) {
      "$element cannot be an attack element - only level 1 elements can be"
    }
  }

  companion object {

    /**
     * Builds an effect that lasts [durationSeconds], rounding to whole ticks - 9.6 seconds at 1.2 per
     * tick is eight of them.
     */
    fun lasting(
      casterId: EntityId,
      skillId: Long,
      skillLevel: Int,
      radiusTiles: Long,
      damagePerTick: Int,
      tickIntervalSeconds: Float,
      durationSeconds: Float,
      element: Element = Element.NORMAL,
      mechanics: AreaMechanics = AreaMechanics.NONE,
      hitsPerTick: Int = 1
    ): AreaEffect = AreaEffect(
      casterId = casterId,
      skillId = skillId,
      skillLevel = skillLevel,
      radiusTiles = radiusTiles,
      damagePerTick = damagePerTick,
      hitsPerTick = hitsPerTick,
      tickIntervalSeconds = tickIntervalSeconds,
      remainingTicks = (durationSeconds / tickIntervalSeconds).roundToInt(),
      element = element,
      mechanics = mechanics
    )
  }
}
