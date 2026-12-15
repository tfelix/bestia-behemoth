package net.bestia.zone.ai.perception

import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.WorkArea
import net.bestia.zone.ai.profile.BestiaJob
import net.bestia.zone.bestia.diary.BestiaHappened
import net.bestia.zone.bestia.diary.BestiaNews
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.session.ConnectionInfoService
import org.springframework.stereotype.Component

/**
 * Tells a follower where its master stands while its master plays: the master, or the bestia the player drives.
 * When its master leaves, a follower with a named area walks there, see `PlaceSense`; one without stays put.
 */
@Component
class FollowSense(
  private val sessions: ConnectionInfoService,
  private val news: BestiaNews = BestiaNews { },
) : Sense {

  override val name = "follow"

  override val intervalSeconds = 1f

  override val reads: ComponentClassSet = setOf(OwnedBestia::class, Position::class)

  override fun sense(context: SenseContext) {
    if (context.recall(BestiaDomain.MAIN_JOB) != BestiaJob.FOLLOW) return
    val owned = context.world.get(context.entityId, OwnedBestia::class) ?: return
    val played = sessions.playedEntityOf(owned.masterId)
    // Driven itself: its own AI rests, and its master has not left.
    if (played == context.entityId) return

    val masterAt = played?.let { context.world.get(it, Position::class)?.toVec3L() }
    val wasAtPlay = context.recall(BestiaDomain.MASTER_AT_PLAY) == true
    context.remember(BestiaDomain.MASTER_AT_PLAY, masterAt != null)
    if (masterAt != null) {
      context.remember(BestiaDomain.MASTER_POSITION, masterAt)
      return
    }

    context.forget(BestiaDomain.MASTER_POSITION)
    if (wasAtPlay && context.recall(BestiaDomain.AREA_PLACE_ID) == null) stayPut(context, owned)
  }

  /** With no area to go to, where its master left it becomes its home, and its fallback job works around it. */
  private fun stayPut(context: SenseContext, owned: OwnedBestia) {
    context.remember(BestiaDomain.HOME_POSITION, context.position, Blackboard.PERMANENT)
    BestiaDomain.WORK_AREAS.forEach { key ->
      context.recall(key)?.let { context.remember(key, WorkArea(context.position, it.radius), Blackboard.PERMANENT) }
    }
    news.tell(BestiaHappened(this, owned.masterId, owned.playerBestiaId, BestiaHappened.Kind.FOLLOW_NO_HOME))
  }
}
