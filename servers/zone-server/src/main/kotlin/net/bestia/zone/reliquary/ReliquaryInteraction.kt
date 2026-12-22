package net.bestia.zone.reliquary

import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.prop.PropInteraction
import net.bestia.zone.reliquary.ecs.Reliquary
import net.bestia.zone.townsfolk.ecs.Wanted
import net.bestia.zone.townsfolk.knowledge.Knowledge
import net.bestia.zone.townsfolk.rumour.RumourKind
import net.bestia.zone.townsfolk.rumour.RumourService
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import java.time.Clock

/**
 * Clicking a temple's treasury box takes an artifact out of it. Nobody may: it is theft at the highest tier, the
 * town talks of it, and whoever saw it names the thief.
 */
@Component
class ReliquaryInteraction(
  private val reliquaries: Reliquaries,
  private val jobs: AsyncJobExecutor,
  private val view: WorldView,
  private val honor: HonorService,
  private val rumours: RumourService,
  private val clock: Clock = Clock.systemUTC(),
) : PropInteraction {

  override val kind = StaticEntityKind.RELIQUARY
  override val checksReachItself = true

  override fun interact(world: World, actorId: EntityId, propId: EntityId): OpError? {
    val town = world.get(propId, Reliquary::class)?.settlement ?: return null
    val boxAt = world.get(propId, Position::class)?.toVec3L() ?: return null
    val master = world.get(actorId, Master::class) ?: return OpError.REQUEST_REFUSED
    val actorAt = world.get(actorId, Position::class)?.toVec3L() ?: return null
    if (actorAt.distance(boxAt) > REACH) {
      return OpError.COLLECT_OUT_OF_RANGE
    }

    val thief = LivingChronicle.Doer(master.masterId, master.name)
    jobs.submit(thief.masterId) {
      val stolen = reliquaries.steal(thief, town) ?: return@submit
      view.post { afterTheTheft(this, actorId, town, boxAt, stolen) }
    }

    return null
  }

  private fun afterTheTheft(world: World, thiefId: EntityId, town: Int, boxAt: Vec3L, stolen: Reliquaries.Stolen) {
    world.get(thiefId, Inventory::class)?.addItem(stolen.item.toLiveItem())
    val recorded = honor.record(world, HonorAct.STEAL_LEGENDARY, thiefId, boxAt)
    val thiefName = world.get(thiefId, Master::class)?.name
    if (recorded.grudges.isNotEmpty()) {
      // A guard among the witnesses goes after the thief, see `ThiefSense`.
      world.add(thiefId, Wanted(town, clock.millis() + WANTED_FOR_MS, recorded.grudges.toSet()))
    }

    val artifact = ARTIFACT_SLOT to Knowledge.Slot.Name(stolen.name)
    if (recorded.grudges.isNotEmpty() && thiefName != null) {
      rumours.post(RumourKind.RELIC_STOLEN_SEEN, boxAt.x, boxAt.y, strength = 1.0, slots = mapOf(artifact, NAME_SLOT to Knowledge.Slot.Name(thiefName)))
    } else {
      rumours.post(RumourKind.RELIC_STOLEN, boxAt.x, boxAt.y, strength = 1.0, slots = mapOf(artifact))
    }
  }

  private companion object {
    /** Position units: a hand's reach from beside the box. */
    const val REACH = 3L

    /** How long the guards who saw it go after the thief, for as long as the thief stays in town. */
    const val WANTED_FOR_MS = 10 * 60 * 1000L

    /** Match `slots` of `RELIC_STOLEN` and `RELIC_STOLEN_SEEN` in `townsfolk/rumours.yml`. */
    const val ARTIFACT_SLOT = "artifact"
    const val NAME_SLOT = "name"
  }
}
