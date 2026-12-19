package net.bestia.zone.doomsday.destroyer

import net.bestia.zone.cluster.news.NewsListener
import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.doomsday.DoomAvatarFall
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.observe.KillFact
import net.bestia.zone.entity.observe.KillObserver
import org.springframework.stereotype.Component

/**
 * Notices when the players bring the Destroyer down, also as the Avatar of the Last Stand. Heard on the tick and acted
 * on by [DestroyerThreat] off it.
 */
@Component
class DestroyerFall(
  private val news: NodeNews? = null,
  private val nanoTime: () -> Long = System::nanoTime,
) : KillObserver, NewsListener<DestroyerFall.Fell> {

  /** Told to the other nodes: the one that directs the doom may not be the one it fell on. */
  class Fell

  override val hears = Fell::class


  override val reads: ComponentClassSet = emptySet()
  override val writes: ComponentClassSet = emptySet()

  @Volatile
  private var fellAtNanos: Long? = null

  override fun onKill(world: World, kill: KillFact) {
    val event = kill.event ?: return
    if (event.event == EVENT || event.event == DoomAvatarFall.EVENT && event.subjectId == AVATAR_SUBJECT) {
      fellAtNanos = nanoTime()
      news?.tell(Fell())
    }
  }

  override fun heard(news: Fell) {
    fellAtNanos = nanoTime()
  }

  /** Whether it fell since the last ask. */
  fun take(): Boolean {
    val at = fellAtNanos ?: return false
    fellAtNanos = null

    // Only the directing node asks. On a node that takes the direction over later, an old fall must not count.
    return nanoTime() - at < FRESH_NANOS
  }

  companion object {
    private const val FRESH_NANOS = 600_000_000_000L

    const val EVENT = "Destroyer"

    /** Tells the Destroyer apart from another threat's Avatar. */
    const val AVATAR_SUBJECT = 263L
  }
}
