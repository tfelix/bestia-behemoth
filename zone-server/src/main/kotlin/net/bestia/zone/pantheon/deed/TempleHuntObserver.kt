package net.bestia.zone.pantheon.deed

import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.observe.KillFact
import net.bestia.zone.entity.observe.KillObserver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.questgen.QuestgenConfig
import org.springframework.stereotype.Component

/**
 * Counts the kills of each master among a pack that troubles a temple town, close to its den. So many make a hunt
 * the town's priest counts as a deed. On the tick; the count is lost with a restart, a hunt is short.
 */
@Component
class TempleHuntObserver(
  private val dens: TempleDens,
  private val deeds: TempleDeeds,
  private val jobs: AsyncJobExecutor,
  private val config: QuestgenConfig,
) : KillObserver {

  override val reads: ComponentClassSet = setOf(Master::class)
  override val writes: ComponentClassSet = emptySet()

  /** Kills so far, by master id and den. */
  private val kills = HashMap<Pair<Long, Long>, Int>()

  override fun onKill(world: World, kill: KillFact) {
    val den = kill.denFeatureId ?: return
    val town = dens.townOf(den) ?: return
    if (kill.creditedMasters.isEmpty() || !dens.isAtDen(den, kill.position)) return

    for (masterEntityId in kill.creditedMasters) {
      val masterId = world.get(masterEntityId, Master::class)?.masterId ?: continue
      val count = kills.merge(masterId to den, 1, Int::plus)!!
      if (count >= config.templeHuntKills) {
        kills.remove(masterId to den)
        jobs.submit(masterId) { deeds.hunted(masterId, town, den) }
      }
    }
  }
}
