package net.bestia.zone.questgen.ending

import net.bestia.zone.casting.ritual.RitualObserver
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.observe.DeedFact
import net.bestia.zone.entity.observe.DeedObserver
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.questgen.seed.CrackingSealWatch
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component
import kotlin.math.hypot

/**
 * Who stayed to the end of a ritual beside a cracking seal helped bind it: that is the deed the seal quest's last
 * step asks for. On the tick.
 */
@Component
class SealRitualDeeds(
  private val seals: CrackingSealWatch,
  private val deedObservers: List<DeedObserver> = emptyList(),
) : RitualObserver {

  override fun onRitualCompleted(world: World, at: Vec3L, participants: List<EntityId>) {
    val bound = seals.crackingNow().filterValues { hypot((it.x - at.x).toDouble(), (it.y - at.y).toDouble()) <= REACH_METRES }.keys
    for (monster in bound) {
      participants.forEach { id ->
        deedObservers.forEach { it.onDeed(world, DeedFact(id, DeedFact.Deed.EXAMINED, WorldTarget.seal(monster))) }
      }
    }
  }

  private companion object {
    /** As far as a ritual reinforces the seal, see `CrackingSeals`. */
    const val REACH_METRES = 60.0
  }
}
