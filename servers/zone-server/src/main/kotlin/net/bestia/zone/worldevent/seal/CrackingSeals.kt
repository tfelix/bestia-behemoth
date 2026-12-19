package net.bestia.zone.worldevent.seal

import net.bestia.zone.cluster.news.NewsListener
import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.casting.ritual.RitualObserver
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.util.EntityId
import net.bestia.zone.worldevent.contract.ContributionLedger
import org.springframework.stereotype.Component
import net.bestia.zone.fact.ecs.KnownFacts
import net.bestia.zone.worldboss.SealRites
import net.bestia.zone.questgen.seed.CrackingSealWatch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.hypot

/**
 * The seals cracking now, and which of them a ritual reinforced. A ritual held at a cracking seal reinforces it and
 * is work for its event, as one held at a rift's gate is. Rituals arrive on the tick; the event reads off it.
 */
@Component
class CrackingSeals(
  private val ledger: ContributionLedger,
  private val news: NodeNews? = null,
) : RitualObserver, CrackingSealWatch, NewsListener<CrackingSeals.News> {

  /**
   * The directing node watches a seal, the ritual is held on the node that simulates it: both tell the other.
   *
   * @property at set while the seal is watched, null once it is forgotten
   */
  class News(val subjectId: Long, val at: Vec3L?, val monster: Int?, val isReinforced: Boolean, val byRite: Boolean)

  override val hears = News::class

  override fun heard(news: News) {
    if (news.at == null) {
      drop(news.subjectId)
      return
    }
    cracking[news.subjectId] = Watch(news.at, news.monster)
    if (news.isReinforced) reinforced += news.subjectId
    if (news.byRite) byRite += news.subjectId
  }


  /** @param monster the world boss a crystal holds, or null for a seal stone */
  private class Watch(val at: Vec3L, val monster: Int?)

  private val cracking = ConcurrentHashMap<Long, Watch>()
  private val reinforced = ConcurrentHashMap.newKeySet<Long>()
  private val byRite = ConcurrentHashMap.newKeySet<Long>()

  fun watch(subjectId: Long, at: Vec3L, monster: Int? = null) {
    cracking[subjectId] = Watch(at, monster)
    news?.tell(News(subjectId, at, monster, isReinforced = false, byRite = false))
  }

  fun forget(subjectId: Long) {
    drop(subjectId)
    news?.tell(News(subjectId, at = null, monster = null, isReinforced = false, byRite = false))
  }

  private fun drop(subjectId: Long) {
    cracking -= subjectId
    reinforced -= subjectId
    byRite -= subjectId
  }

  fun isWatched(subjectId: Long): Boolean = cracking.containsKey(subjectId)

  override fun crackingNow(): Map<Int, Vec3L> {
    return cracking.values.mapNotNull { watch -> watch.monster?.let { it to watch.at } }.toMap()
  }

  fun isReinforced(subjectId: Long): Boolean = subjectId in reinforced

  /** Whether a master who knows the rite the boss was bound with took part in reinforcing it. */
  fun wasReinforcedByRite(subjectId: Long): Boolean = subjectId in byRite

  override fun onRitualCompleted(world: World, at: Vec3L, participants: List<EntityId>) {
    cracking.filter { (_, watch) -> hypot((watch.at.x - at.x).toDouble(), (watch.at.y - at.y).toDouble()) <= REINFORCE_RADIUS_METRES }
      .forEach { (subjectId, watch) ->
        reinforced += subjectId
        val rite = watch.monster?.let(SealRites::riteOf)
        participants.forEach { id ->
          val master = world.get(id, Master::class) ?: return@forEach
          val knowsTheRite = rite != null && world.get(id, KnownFacts::class)?.knows(rite) == true
          if (knowsTheRite) byRite += subjectId
          val work = if (knowsTheRite) WORK_PER_RITUAL * RITE_KNOWER_FACTOR else WORK_PER_RITUAL
          ledger.add(ContributionLedger.Key(OLD_SEAL, subjectId), master.masterId, master.name, ContributionLedger.Axis.WORK, work)
        }
        news?.tell(News(subjectId, watch.at, watch.monster, isReinforced = true, byRite = subjectId in byRite))
      }
  }

  private companion object {
    const val OLD_SEAL = "OldSeal"

    /** A Mana Circle set up beside the seal: wide enough for a crystal in a town square. */
    const val REINFORCE_RADIUS_METRES = 60.0

    /** As a ritual at a rift's gate. */
    const val WORK_PER_RITUAL = 30.0

    /** A master who knows the rite does the binding right, and the event counts it so. */
    const val RITE_KNOWER_FACTOR = 2.0
  }
}
