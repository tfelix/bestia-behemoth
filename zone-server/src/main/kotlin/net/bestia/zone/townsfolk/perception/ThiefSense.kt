package net.bestia.zone.townsfolk.perception

import net.bestia.zone.aoi.AoiLayer
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.ai.perception.Sense
import net.bestia.zone.ai.perception.SenseContext
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.townsfolk.domain.TownsfolkDomain
import net.bestia.zone.townsfolk.ecs.Townsfolk
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity
import net.bestia.zone.townsfolk.ecs.Wanted
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.settlement.TownCovering
import org.springframework.stereotype.Component
import java.time.Clock

/**
 * A guard who saw a theft from the temple recognises the thief while the thief is still in town, and picks who to
 * strike: one of the thief's bestias first, the thief only where no ward protects them. Wards keep a master safe on
 * purpose; a bestia fights for its master and is fought.
 *
 * Only for townsfolk whose trade holds its ground in a fight. Everybody else runs for a door.
 */
@Component
class ThiefSense(
  private val aoi: EntityAOIService,
  private val towns: TownCovering,
  private val clock: Clock = Clock.systemUTC(),
) : Sense {

  override val name = "thief"

  /** As often as [ShelterSense]: a thief who runs is out of reach in a few seconds. */
  override val intervalSeconds = 1f

  override val reads: ComponentClassSet =
    setOf(Townsfolk::class, Wanted::class, Master::class, OwnedBestia::class, Position::class, StatusEffects::class)

  override fun sense(context: SenseContext) {
    val identity = context.world.get(context.entityId, Townsfolk::class)?.identity
    val holdsGround = context.recall(TownsfolkDomain.OCCUPATION)?.holdsGround == true
    val thief = identity?.takeIf { holdsGround }?.let { thiefSeenBy(context.world, it, context.position) }
    val target = thief?.let { strikeAt(context.world, it, context.position) }
    val targetAt = target?.let { context.world.get(it, Position::class)?.toVec3L() }
    if (target == null || targetAt == null) {
      context.forget(TownsfolkDomain.THIEF_ID)
      context.forget(TownsfolkDomain.THIEF_POSITION)
      return
    }

    context.remember(TownsfolkDomain.THIEF_ID, target)
    context.remember(TownsfolkDomain.THIEF_POSITION, targetAt)
  }

  /** A master [identity] saw stealing in its own town, still in that town and still wanted. */
  private fun thiefSeenBy(world: World, identity: Long, at: Vec3L): EntityId? {
    val settlement = TownsfolkIdentity.settlementOf(identity)
    val now = clock.millis()

    return nearby(at).firstOrNull { id ->
      val wanted = world.get(id, Wanted::class) ?: return@firstOrNull false
      val thiefAt = world.get(id, Position::class)?.toVec3L() ?: return@firstOrNull false
      wanted.settlement == settlement && identity in wanted.seenBy && wanted.untilMs > now &&
        towns.settlementAt(thiefAt) == settlement
    }
  }

  private fun strikeAt(world: World, thief: EntityId, at: Vec3L): EntityId? {
    val masterId = world.get(thief, Master::class)?.masterId ?: return null
    val bestia = nearby(at)
      .filter { world.get(it, OwnedBestia::class)?.masterId == masterId && world.isAlive(it) }
      .minByOrNull { world.get(it, Position::class)?.toVec3L()?.distance(at) ?: Long.MAX_VALUE }
    val warded = world.get(thief, StatusEffects::class)?.hasEffect(StatusEffectId.WARDED.id) == true

    return bestia ?: thief.takeUnless { warded }
  }

  private fun nearby(at: Vec3L): Collection<EntityId> {
    return aoi.queryEntitiesInCube(at, PURSUIT_RADIUS * 2, AoiLayer.DYNAMIC_ONLY)
  }

  companion object {
    /** How far a guard sees and follows a thief, in tiles. A town's streets, not the fields beyond. */
    const val PURSUIT_RADIUS = 24L
  }
}
