package net.bestia.zone.blackboard.bodyguard

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.blackboard.AssignedCommissions
import net.bestia.zone.blackboard.BlackboardRequest
import net.bestia.zone.blackboard.BoardVisit
import net.bestia.zone.blackboard.CommissionKind
import net.bestia.zone.blackboard.persistence.BlackboardPostingRepository
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.postal.office.PostOffices
import net.bestia.zone.postal.parcel.RouteDanger
import net.bestia.zone.quest.ObjectiveKind
import net.bestia.zone.quest.ObjectiveScope
import net.bestia.zone.quest.QuestDraft
import net.bestia.zone.quest.QuestObjective
import net.bestia.zone.quest.QuestOrigin
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration

/**
 * Bodyguard commissions: the issuer hires a guard for its own trip to another town. See "Bodyguard" on the questing
 * page of the design docs. [BodyguardWatchSystem] sees the issuer arrive or die. Off the tick.
 */
@Service
class BodyguardCommissions(
  private val assigned: AssignedCommissions,
  private val postings: BlackboardPostingRepository,
  private val routes: RouteDanger,
  private val offices: PostOffices,
  private val world: WorldView,
  private val clock: Clock = Clock.systemUTC(),
) {

  fun post(visit: BoardVisit, request: BlackboardRequest.PostBodyguard): OpError? {
    val origin = visit.settlement
    val route = origin?.takeIf { it != request.destination }?.let { routes.between(it, request.destination) }
    if (route == null) {
      LOG.warn { "Master ${visit.masterId} asked for a bodyguard from $origin to ${request.destination}, which has no road" }
      return OpError.REQUEST_REFUSED
    }
    if (Duration.ofMinutes(request.jobMinutes.toLong()) < route.walkingTime) {
      return OpError.COMMISSION_JOB_TIME_TOO_SHORT
    }
    // Whoever travels is the one to guard: the master, or the bestia that posted it.
    val issuerLevel = world.read { get(visit.actorEntityId, Level::class)?.level } ?: 1
    val town = world.read { offices.officeOf(request.destination)?.name }.orEmpty()
    val args = mapOf("name" to TextArg.Name(visit.worker?.name ?: visit.masterName), "town" to TextArg.Name(town))
    val draft = QuestDraft(
      origin = QuestOrigin.BLACKBOARD,
      title = TextRef(TITLE_KEY, args),
      suggestedLevel = route.dangerLevel,
      deadline = clock.instant().plus(Duration.ofDays(request.days.toLong())),
      objectives = listOf(QuestObjective(ObjectiveKind.ARRIVE, ObjectiveScope.PERSONAL, 1, text = TextRef(ARRIVE_KEY, args))),
      rewards = emptyList(),
      poster = QuestDraft.Poster(visit.masterId, visit.masterName),
    )
    val terms = AssignedCommissions.Terms(
      kind = CommissionKind.BODYGUARD,
      reward = request.reward,
      days = request.days,
      jobTime = Duration.ofMinutes(request.jobMinutes.toLong()),
      subjectLevel = issuerLevel,
      effortSeconds = route.walkingTime.seconds.toDouble(),
      draft = draft,
      origin = origin,
      destination = request.destination,
    )

    return assigned.post(visit, terms)
  }

  /** The issuer reached the town with its guard close by: the guard did its job. */
  fun arrived(questId: Long) {
    assigned.complete(questId)
  }

  /** The issuer died on the way. That is a genuine attempt that failed. */
  @Transactional
  fun issuerDied(questId: Long) {
    val posting = postings.findLockedByQuestId(questId)?.takeUnless { it.settled } ?: return
    assigned.fail(posting)
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    const val TITLE_KEY = "QUEST_BODYGUARD_TITLE"
    const val ARRIVE_KEY = "QUEST_BODYGUARD_ARRIVE"
  }
}
