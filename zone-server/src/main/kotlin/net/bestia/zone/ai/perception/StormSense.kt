package net.bestia.zone.ai.perception

import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.status.scripts.Camped
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.prop.PlayerStructureRegistry
import net.bestia.zone.structure.Roofs
import net.bestia.zone.weather.StormSky
import net.bestia.zone.world.settlement.ShelterDoors
import org.springframework.stereotype.Component

/**
 * Notices a storm where an owned bestia stands, whether it is covered there, and where it would wait the storm out.
 * Wild mobs weather it out, so only a bestia with a courage step is looked at.
 */
@Component
class StormSense(
  private val sky: StormSky,
  private val roofs: Roofs,
  private val doors: ShelterDoors,
  private val structures: PlayerStructureRegistry,
) : Sense {

  override val name = "storm"

  /** Weather changes by the Bestia hour; five seconds is only how long a bestia stands in the rain unaware. */
  override val intervalSeconds = 5f

  override val reads: ComponentClassSet = setOf(OwnedBestia::class, StatusEffects::class)

  override fun sense(context: SenseContext) {
    context.recall(BestiaDomain.SHELTERS_FROM_STORMS) ?: return

    val storm = sky.isStormAt(context.position)
    context.remember(BestiaDomain.STORM_HERE, storm)
    if (!storm) {
      context.forget(BestiaDomain.UNDER_ROOF)
      context.forget(BestiaDomain.SHELTER_SPOT)
      return
    }
    context.remember(BestiaDomain.UNDER_ROOF, isCovered(context))

    // The roof it set off for is the roof it reaches: one picked again every sweep would turn it round mid-walk.
    if (context.recall(BestiaDomain.SHELTER_SPOT) != null) return
    if (!BestiaDomain.seeksShelter(context.agent.memory.snapshot())) return
    spotFor(context)?.let { context.remember(BestiaDomain.SHELTER_SPOT, it) }
  }

  private fun isCovered(context: SenseContext): Boolean {
    val effects = context.world.get(context.entityId, StatusEffects::class)
    val camp = effects?.activeEffects?.firstOrNull { it.definitionId == StatusEffectId.CAMPED.id }

    return (camp != null && camp.level >= Camped.SHELTER_LEVEL) || roofs.isRoofedAt(context.position)
  }

  /** Its master's own roof first, then a town's door, then home. It never hides in another player's building. */
  private fun spotFor(context: SenseContext): Vec3L? {
    val masterId = context.world.get(context.entityId, OwnedBestia::class)?.masterId ?: return null
    val home = context.recall(BestiaDomain.HOME_POSITION)
    val near = { spot: Vec3L -> spot.distance(context.position) <= SHELTER_REACH }

    val ownSpots = structures.all()
      .filter { it.ownerMasterId == masterId && !it.isUnderConstruction }
      .map { it.position } + listOfNotNull(home)
    val ownRoof = ownSpots.filter { near(it) && roofs.isRoofedAt(it) }.minByOrNull { it.distance(context.position) }
    val townDoor = { doors.near(context.position, SHELTER_REACH).minByOrNull { it.distance(context.position) } }

    return ownRoof ?: townDoor() ?: home
  }

  companion object {
    /** How far a bestia walks for a roof, in tiles. Beyond that it goes home, wherever home is. */
    const val SHELTER_REACH = 64L
  }
}
