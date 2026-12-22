package net.bestia.zone.battle.ecs.skill

import net.bestia.protocol.CastingComponentSmsgProto.CastOutcome
import net.bestia.zone.battle.ecs.status.IsStatusValueDirty
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.skill.SkillArea
import net.bestia.zone.sync.Removable
import net.bestia.zone.sync.SyncTargets
import net.bestia.zone.sync.Countdown
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.message.EntitySMSG
import net.bestia.zone.util.EntityId

/**
 * Marks an entity as channelling a skill with a cast time. It carries everything needed to resolve
 * the skill once [remainingSeconds] hits zero, so the original activation message does not have to be
 * kept around. [net.bestia.zone.casting.ecs.CastingSystem] drives the countdown and hands the finished cast to
 * [net.bestia.zone.casting.SkillExecutionService].
 *
 * Synced to everyone in range via the [Dirtyable] pipeline so bystanders see the cast bar too, at the
 * throttled cadence [Countdown] describes rather than every tick. It is [Removable]: cancelling a
 * cast is simply removing this component, which re-sends [CastingComponentSMSG] with `removed = true`
 * and the [outcome].
 */
class Casting(
  val skillId: Long,
  val skillLevel: Int,
  /**
   * Set for ENEMY/FRIENDLY targeted skills, null for (AOE_)GROUND ones - exactly one of this and
   * [targetPosition] is non-null.
   */
  val targetEntityId: EntityId?,
  val targetPosition: Vec3L?,
  val totalSeconds: Float,
  remainingSeconds: Float = totalSeconds,
  /** The choice sent with the activation, kept for when the cast resolves. */
  val args: List<Long> = emptyList(),
  /** The ground the cast is about to hit, or null for one that hits no area. */
  val area: SkillArea? = null,
) : Countdown(remainingSeconds), Removable {

  /** How the cast ended, once it is removed: whoever removes it early leaves this as it is. */
  var outcome: CastOutcome = CastOutcome.CAST_INTERRUPTED

  init {
    require(totalSeconds > 0f) { "Casting requires a positive totalSeconds, got $totalSeconds" }
    require(targetEntityId != null || targetPosition != null) {
      "Casting needs either a target entity or a target position"
    }
  }

  override fun toEntityMessage(entityId: Long, removed: Boolean): EntitySMSG =
    CastingComponentSMSG(
      entityId = entityId,
      remainingSeconds = remainingSeconds.coerceAtLeast(0f),
      totalSeconds = totalSeconds,
      removed = removed,
      skillId = skillId,
      outcome = outcome,
      area = area,
      targetPosition = targetPosition.takeIf { area != null && !area.aroundCaster },
    )

  // Bystanders see the cast bar as well, so this is a public broadcast rather than owner-only.
  override fun syncTargets(world: World, entityId: EntityId): SyncTargets = SyncTargets.PublicInRange

  companion object {
    /**
     * Ends [entityId]'s cast. A caster who walks while casting walks slower only for as long as the bar runs, so
     * its speed is recalculated as the cast ends.
     */
    fun end(world: World, entityId: EntityId) {
      if (!world.has(entityId, Casting::class)) return
      world.remove(entityId, Casting::class)
      if (movesWhileCasting(world, entityId)) world.add(entityId, IsStatusValueDirty)
    }

    fun movesWhileCasting(world: World, entityId: EntityId): Boolean {
      return (world.get(entityId, CombatStats::class)?.values?.castMovePercent ?: 0) > 0
    }
  }
}
