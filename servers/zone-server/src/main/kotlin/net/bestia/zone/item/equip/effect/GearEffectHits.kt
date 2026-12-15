package net.bestia.zone.item.equip.effect

import net.bestia.zone.battle.damage.HitForm
import net.bestia.zone.battle.ecs.damage.LandedHits
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Keeps the tick's landed weapon blows and killing blows for [GearEffectSystem], which reads whether the one who
 * landed them wears anything that answers to it.
 */
@Component
class GearEffectHits : LandedHits {

  private val landed = ConcurrentLinkedQueue<LandedHits.LandedHit>()

  override fun landed(hit: LandedHits.LandedHit) {
    if (hit.kind.form == HitForm.PHYSICAL || isKill(hit)) landed.add(hit)
  }

  fun drain(): List<LandedHits.LandedHit> {
    return generateSequence { landed.poll() }.toList()
  }

  companion object {
    fun isKill(hit: LandedHits.LandedHit): Boolean {
      return hit.healthBefore > 0 && hit.healthAfter == 0
    }
  }
}
