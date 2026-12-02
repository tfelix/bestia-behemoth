package net.bestia.zone.artificer.altar

import net.bestia.zone.battle.ecs.damage.LandedHits
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentLinkedQueue

/** Keeps the killing blows of the tick for [RiftSiphonSystem], which reads whether the killer holds a Rift Siphon. */
@Component
class RiftSiphonKills : LandedHits {

  private val kills = ConcurrentLinkedQueue<LandedHits.LandedHit>()

  override fun landed(hit: LandedHits.LandedHit) {
    if (hit.healthBefore > 0 && hit.healthAfter == 0) kills.add(hit)
  }

  fun drain(): List<LandedHits.LandedHit> {
    return generateSequence { kills.poll() }.toList()
  }
}
