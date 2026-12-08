package net.bestia.zone.quest

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.entity.observe.DeedFact
import net.bestia.zone.quest.ecs.TrackedDeed
import net.bestia.zone.quest.ecs.TrackedKill
import net.bestia.zone.quest.ecs.TrackedObjectives
import net.bestia.zone.quest.persistence.Quest
import net.bestia.zone.quest.persistence.QuestLogEntry
import net.bestia.zone.quest.persistence.QuestLogEntryRepository
import net.bestia.zone.quest.persistence.QuestRepository
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.repository.findByIdOrNull
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * The quests sources make and the logs of the masters who took them. Sources decide what a quest asks and when it
 * ends; this keeps the records and announces every change with a [QuestChangedEvent]. Off the tick: every call
 * reads or writes the database.
 */
@Service
class QuestService(
  private val quests: QuestRepository,
  private val entries: QuestLogEntryRepository,
  private val events: ApplicationEventPublisher,
  private val config: QuestConfig,
  private val live: LiveQuests,
  private val crews: QuestCrews,
  private val clock: Clock = Clock.systemUTC(),
  private val leases: JobLeases = JobLeases.ALL_HELD,
) {

  @Transactional
  fun create(draft: QuestDraft): Quest {
    val quest = quests.save(
      Quest(
        origin = draft.origin,
        title = draft.title,
        suggestedLevel = draft.suggestedLevel,
        deadline = draft.deadline,
        objectives = draft.objectives,
        rewards = draft.rewards,
        posterMasterId = draft.poster?.masterId,
        posterName = draft.poster?.name ?: draft.issuer,
        createdAt = clock.instant(),
        assigned = draft.assigned,
        stake = draft.stake,
        jobTime = draft.jobTime,
      )
    )
    events.publishEvent(QuestChangedEvent(quest.id))

    return quest
  }

  /**
   * @param fromStage where the master comes in. A master who picked up the trail somewhere along the way skips
   *   the stages before it, which count as done. No decide may lie before it, or the branches after it would have
   *   no pick.
   * @return the refusal, or null when the quest is now in [masterId]'s log.
   */
  @Transactional
  fun accept(masterId: Long, questId: Long, worker: QuestWorker? = null, fromStage: Int = 0): OpError? {
    val quest = quests.findByIdOrNull(questId) ?: return OpError.QUEST_CLOSED
    if (quest.assigned) {
      LOG.warn { "Master $masterId tried to accept assigned quest $questId without taking it on" }
      return OpError.REQUEST_REFUSED
    }
    require(fromStage in 0 until quest.stageCount) { "Quest $questId has no stage $fromStage" }
    require(quest.objectives.none { it.stage < fromStage && it.kind == ObjectiveKind.DECIDE }) {
      "Quest $questId cannot be joined behind a decide"
    }

    return refusalToAccept(masterId, quest) ?: run {
      enter(masterId, quest, worker, fromStage)
      null
    }
  }

  /**
   * Gives an assigned quest to [masterId] alone. Its deadline becomes the end of the job, counted from now. Joins
   * the caller's transaction, so a source takes the stake and assigns as one change.
   *
   * @return the refusal, or null when the quest is now [masterId]'s.
   */
  @Transactional
  fun assign(masterId: Long, questId: Long, worker: QuestWorker? = null): OpError? {
    val quest = quests.findLocked(questId) ?: return OpError.QUEST_CLOSED
    val jobTime = requireNotNull(quest.jobTime) { "Quest $questId is not assigned" }
    refusalToAccept(masterId, quest)?.let { return it }
    if (entries.findAllByQuestId(questId).isNotEmpty()) {
      return OpError.QUEST_TAKEN
    }

    quest.deadline = clock.instant().plus(jobTime)
    enter(masterId, quest, worker)

    return null
  }

  /** Who works the quest for [masterId]: one of its bestias, or null for the master itself. */
  @Transactional(readOnly = true)
  fun workerOf(masterId: Long, questId: Long): QuestWorker? {
    val entry = entries.findByMasterIdAndQuestId(masterId, questId) ?: return null
    val bestia = entry.workerBestiaId ?: return null

    return QuestWorker(bestia, entry.workerName.orEmpty())
  }

  @Transactional(readOnly = true)
  fun isAssigned(questId: Long): Boolean {
    return quests.findByIdOrNull(questId)?.assigned == true
  }

  @Transactional(readOnly = true)
  fun objectivesOf(questId: Long): List<QuestObjective> {
    return quests.findByIdOrNull(questId)?.objectives.orEmpty()
  }

  /** Who accepted the quest, each master or the bestia working it for that master. */
  @Transactional(readOnly = true)
  fun signersOf(questId: Long): Set<QuestSigner> {
    return entries.findAllByQuestId(questId).mapTo(HashSet()) { QuestSigner(it.masterId, it.workerBestiaId) }
  }

  /** The masters who accepted the quest, without its poster. */
  @Transactional(readOnly = true)
  fun acceptersOf(questId: Long): Set<Long> {
    return entries.findAllByQuestId(questId).mapTo(HashSet()) { it.masterId }
  }

  /** The EXP the quest says it pays, before anything wears it down. */
  @Transactional(readOnly = true)
  fun expRewardOf(questId: Long): Long {
    return quests.findByIdOrNull(questId)?.rewards?.firstOrNull { it.kind == QuestReward.Kind.EXP }?.amount ?: 0
  }

  @Transactional(readOnly = true)
  fun deadlineOf(questId: Long): Instant? {
    return quests.findByIdOrNull(questId)?.deadline
  }

  private fun refusalToAccept(masterId: Long, quest: Quest): OpError? {
    if (quest.status != QuestStatus.OPEN) {
      return OpError.QUEST_CLOSED
    }
    if (quest.posterMasterId == masterId || entries.findByMasterIdAndQuestId(masterId, quest.id) != null) {
      LOG.warn { "Master $masterId tried to accept quest ${quest.id} it already holds or posted" }
      return OpError.REQUEST_REFUSED
    }
    if (entries.countByMasterId(masterId) >= config.logCapacity) {
      return OpError.QUEST_LOG_FULL
    }
    if (quest.objectives.any { it.scope == ObjectiveScope.GUILD } && crews.crewOf(masterId) == null) {
      return OpError.GUILD_NOT_A_MEMBER
    }

    return null
  }

  private fun enter(masterId: Long, quest: Quest, worker: QuestWorker?, fromStage: Int = 0) {
    val doneByCrew = countsOfCrew(masterId, quest)
    val entry = entries.save(
      QuestLogEntry(
        masterId, quest, clock.instant(),
        counts = quest.objectives.mapIndexed { index, it -> if (it.stage < fromStage) it.required else doneByCrew[index] },
        workerBestiaId = worker?.playerBestiaId, workerName = worker?.name,
      ).apply { stage = fromStage }
    )
    events.publishEvent(QuestChangedEvent(quest.id))
    if (!moveOnIfStageMet(entry)) {
      val tracked = trackedOf(entry)
      afterCommit { live.track(masterId, tracked) }
    }
  }

  /** What [masterId]'s guild-mates on the quest already did of its guild objectives; 0 for every other one. */
  private fun countsOfCrew(masterId: Long, quest: Quest): List<Int> {
    val zero = quest.objectives.map { 0 }
    val guildObjectives = quest.objectives.indices.filter { quest.objectives[it].scope == ObjectiveScope.GUILD }
    if (guildObjectives.isEmpty()) {
      return zero
    }
    val crew = crews.crewOf(masterId) ?: return zero
    val mates = entries.findAllByQuestId(quest.id).filter { crews.crewOf(it.masterId) == crew }

    return zero.mapIndexed { index, _ -> if (index in guildObjectives) mates.maxOfOrNull { it.counts[index] } ?: 0 else 0 }
  }

  /**
   * Takes the quest out of [masterId]'s log: an accepted quest is dropped, an ended one it posted is cleared.
   * Dropping an assigned quest that still runs fails it for its poster, and its source settles the stake.
   *
   * @return false when there was nothing [masterId] may remove, such as a posted quest still running.
   */
  @Transactional
  fun abandon(masterId: Long, questId: Long): Boolean {
    val entry = entries.findByMasterIdAndQuestId(masterId, questId)
    if (entry != null) {
      val quest = entry.quest
      if (quest.assigned && entry.takesWork) {
        quest.end(QuestStatus.FAILED, clock.instant())
        events.publishEvent(AssignedQuestDroppedEvent(questId, masterId))
        events.publishEvent(QuestChangedEvent(questId))
      }
      entries.delete(entry)
      afterCommit { live.untrack(listOf(masterId), questId) }
      return true
    }

    val posted = quests.findByIdOrNull(questId)?.takeIf { it.posterMasterId == masterId } ?: return false
    if (!posted.status.isEnded) {
      return false
    }
    posted.posterCleared = true

    return true
  }

  /**
   * Counts up to [amount] of [byMasterId]'s work towards shared objective [objectiveIndex], and completes the quest
   * once every shared objective is met. Joins the caller's transaction, so a source pays and counts as one change.
   *
   * @return how much was counted: never more than the objective still needs, and 0 when the quest takes no work.
   */
  @Transactional
  fun advanceShared(questId: Long, objectiveIndex: Int, amount: Int, byMasterId: Long): Int {
    val quest = quests.findLocked(questId) ?: return 0
    val entry = entries.findByMasterIdAndQuestId(byMasterId, questId) ?: return 0
    val objective = quest.objectives[objectiveIndex]
    require(objective.scope == ObjectiveScope.SHARED) { "Objective $objectiveIndex of quest $questId is not shared" }

    val counted = minOf(amount, objective.remaining)
    if (!quest.status.takesWork || counted <= 0) {
      return 0
    }

    quest.objectives = quest.objectives.replaced(objectiveIndex, objective.copy(progress = objective.progress + counted))
    entry.counts = entry.counts.replaced(objectiveIndex, entry.counts[objectiveIndex] + counted)
    if (quest.sharedObjectivesDone) {
      quest.end(QuestStatus.COMPLETED, clock.instant())
    }
    events.publishEvent(QuestChangedEvent(questId))

    return counted
  }

  /**
   * The one prize of the quest is taken. It is over for every master but [winnerMasterId], who goes on with what
   * is left to do. When the winner is not in the quest, it ends for everyone.
   */
  @Transactional
  fun supersede(questId: Long, winnerMasterId: Long?, winnerName: String): List<Long> {
    val quest = quests.findLocked(questId) ?: return emptyList()
    val holders = entries.findAllByQuestId(questId)
    val losers = holders.filter { it.masterId != winnerMasterId && it.supersededBy == null }
    losers.forEach { it.supersededBy = winnerName }
    if (holders.none { it.masterId == winnerMasterId } && !quest.status.isEnded) {
      quest.end(QuestStatus.SUPERSEDED, clock.instant())
    }

    events.publishEvent(QuestChangedEvent(questId))
    val loserIds = losers.map { it.masterId }
    afterCommit { live.untrack(loserIds, questId) }

    return loserIds
  }

  /**
   * [masterId] is done with a quest that stays open: others may still take it and finish it. For a quest many
   * masters do each for themselves.
   */
  @Transactional
  fun completeFor(masterId: Long, questId: Long) {
    val entry = entries.findByMasterIdAndQuestId(masterId, questId)?.takeIf { it.takesWork } ?: return
    entry.completedAt = clock.instant()
    events.publishEvent(QuestChangedEvent(questId))
    afterCommit { live.untrack(listOf(masterId), questId) }
  }

  /**
   * Makes room in the logs of the masters who finished [questId] before [before]. For a quest that never ends,
   * where a finished entry would otherwise stay for good.
   */
  @Transactional
  fun forgetFinishedBefore(questId: Long, before: Instant) {
    val finished = entries.findAllByQuestId(questId).filter { entry -> entry.completedAt?.isBefore(before) == true }
    if (finished.isEmpty()) {
      return
    }

    entries.deleteAll(finished)
    afterCommit { live.untrack(finished.map { it.masterId }, questId) }
  }

  /** Moves the deadline to [within] from now, unless it is closer already. */
  @Transactional
  fun endNoLaterThan(questId: Long, within: Duration) {
    val quest = quests.findLocked(questId) ?: return
    quest.endNoLaterThan(clock.instant().plus(within))
    events.publishEvent(QuestChangedEvent(questId))
  }

  /** Stops new masters joining; work already under way still counts until the source ends the quest. */
  @Transactional
  fun close(questId: Long) {
    val quest = quests.findLocked(questId) ?: return
    quest.close()
    events.publishEvent(QuestChangedEvent(questId))
  }

  /** Ends the quest unless it already ended, as a completion can race a deadline. */
  @Transactional
  fun end(questId: Long, status: QuestStatus) {
    val quest = quests.findLocked(questId)?.takeUnless { it.status.isEnded } ?: return
    quest.end(status, clock.instant())
    events.publishEvent(QuestChangedEvent(questId))
    val holders = entries.findAllByQuestId(questId).map { it.masterId }
    afterCommit { live.untrack(holders, questId) }
  }

  /** Ends a quest that still takes work past its deadline. @return true when this call ended it. */
  @Transactional
  fun expireIfOverdue(questId: Long): Boolean {
    val overdue = quests.findByIdOrNull(questId)?.let { it.status.takesWork && clock.instant().isAfter(it.deadline) } ?: false
    if (overdue) {
      end(questId, QuestStatus.EXPIRED)
    }

    return overdue
  }

  /**
   * Stores a personal objective's new [count], counted on the tick. Absolute rather than a step, so a job that
   * runs twice or late cannot count a kill twice.
   */
  @Transactional
  fun recordPersonal(masterId: Long, questId: Long, objectiveIndex: Int, count: Int) {
    val entry = entries.findByMasterIdAndQuestId(masterId, questId)?.takeIf { it.takesWork } ?: return
    if (count <= entry.counts[objectiveIndex]) {
      return
    }
    entry.counts = entry.counts.replaced(objectiveIndex, count)
    moveOnIfStageMet(entry)
    countForCrew(entry, objectiveIndex)
    events.publishEvent(QuestChangedEvent(questId))
  }

  /**
   * Counts up to [amount] towards personal objective [objectiveIndex], for work a source takes off the tick, such
   * as goods handed over. Joins the caller's transaction, so a source takes and counts as one change.
   *
   * @return how much was counted: never more than the objective still needs, and 0 when it takes no work now.
   */
  @Transactional
  fun advancePersonal(masterId: Long, questId: Long, objectiveIndex: Int, amount: Int): Int {
    val entry = entries.findByMasterIdAndQuestId(masterId, questId) ?: return 0
    val objective = entry.quest.objectives[objectiveIndex]
    require(objective.scope != ObjectiveScope.SHARED) { "Objective $objectiveIndex of quest $questId is shared" }

    val takesWork = entry.takesWork && objective.stage == entry.stage && entry.isFor(objective)
    val counted = minOf(amount, objective.required - entry.counts[objectiveIndex])
    if (!takesWork || counted <= 0) {
      return 0
    }

    entry.counts = entry.counts.replaced(objectiveIndex, entry.counts[objectiveIndex] + counted)
    moveOnIfStageMet(entry)
    countForCrew(entry, objectiveIndex)
    events.publishEvent(QuestChangedEvent(questId))

    return counted
  }

  /**
   * Picks [choiceId] at the decide objective of the stage [masterId] works on. A pick is final.
   *
   * @return the refusal, or null when the pick was taken.
   */
  @Transactional
  fun decide(masterId: Long, questId: Long, choiceId: String): OpError? {
    val entry = entries.findByMasterIdAndQuestId(masterId, questId) ?: return OpError.REQUEST_REFUSED
    val quest = entry.quest
    if (!entry.takesWork) {
      return OpError.QUEST_CLOSED
    }
    val open = quest.objectives.withIndex().firstOrNull { (index, objective) ->
      objective.kind == ObjectiveKind.DECIDE && objective.stage == entry.stage && entry.isFor(objective) && entry.counts[index] == 0
    }
    if (open == null || open.value.choices.none { it.id == choiceId }) {
      LOG.warn { "Master $masterId picked '$choiceId' for quest $questId, which offers no such choice now" }
      return OpError.REQUEST_REFUSED
    }

    entry.counts = entry.counts.replaced(open.index, 1)
    entry.choices = entry.choices + choiceId
    moveOnIfStageMet(entry, choiceId)
    events.publishEvent(QuestChangedEvent(questId))

    return null
  }

  /**
   * Moves on past every stage the master's counts meet. More than one only when guild-mates did a later stage
   * already.
   *
   * @return true when the master moved on.
   */
  private fun moveOnIfStageMet(entry: QuestLogEntry, choice: String? = null): Boolean {
    val quest = entry.quest
    val startedAt = entry.stage
    while (entry.stage < quest.stageCount && entry.stageMet) {
      val done = entry.stage
      entry.stage = entry.stageAfter(done)
      events.publishEvent(
        QuestStageDoneEvent(quest.id, entry.masterId, done, wasLast = entry.stage == quest.stageCount, choice = choice.takeIf { done == startedAt })
      )
    }
    val movedOn = entry.stage != startedAt
    if (movedOn) {
      retrack(entry)
    }

    return movedOn
  }

  /** A guild objective counted for one master counts for every guild-mate on the quest. */
  private fun countForCrew(entry: QuestLogEntry, objectiveIndex: Int) {
    if (entry.quest.objectives[objectiveIndex].scope != ObjectiveScope.GUILD) {
      return
    }
    val crew = crews.crewOf(entry.masterId) ?: return
    val count = entry.counts[objectiveIndex]

    entries.findAllByQuestId(entry.quest.id)
      .filter { it.id != entry.id && it.takesWork && it.counts[objectiveIndex] < count && crews.crewOf(it.masterId) == crew }
      .forEach { mate ->
        mate.counts = mate.counts.replaced(objectiveIndex, count)
        // Its live counts would lag behind, and a kill it counts later would be taken as one already counted.
        if (!moveOnIfStageMet(mate)) {
          retrack(mate)
        }
      }
  }

  private fun retrack(entry: QuestLogEntry) {
    val tracked = trackedOf(entry)
    afterCommit {
      live.untrack(listOf(entry.masterId), entry.quest.id)
      live.track(entry.masterId, tracked)
    }
  }

  /** The personal objectives [masterId] counts on the tick while it plays, for its [ActiveQuests][net.bestia.zone.quest.ecs.ActiveQuests]. */
  @Transactional(readOnly = true)
  fun trackedFor(masterId: Long): TrackedObjectives {
    val tracked = entries.findAllByMasterId(masterId).map { trackedOf(it) }

    return TrackedObjectives(tracked.flatMap { it.kills }, tracked.flatMap { it.deeds })
  }

  /** Every quest [masterId] accepted, then every one it posted and has not cleared. */
  @Transactional(readOnly = true)
  fun logOf(masterId: Long): List<QuestView> {
    val accepted = entries.findAllByMasterId(masterId).map { QuestView.accepted(it) }
    val posted = quests.findAllByPosterMasterId(masterId)
      .filterNot { it.posterCleared }
      .map { QuestView.posted(it) }

    return accepted + posted
  }

  /** Every [origin] quest still taking work, as [masterId] sees it on a board: its own, taken, or on offer. */
  @Transactional(readOnly = true)
  fun boardFor(masterId: Long, origin: QuestOrigin): List<QuestView> {
    val taken = entries.findAllByMasterId(masterId).associateBy { it.quest.id }
    val open = quests.findAllByOriginAndStatusIn(origin, QuestStatus.entries.filter { it.takesWork })

    val takenByOthers = open.filter { it.assigned && it.id !in taken }.map { it.id }
      .let { ids -> if (ids.isEmpty()) emptySet() else entries.findAllByQuestIdIn(ids).map { it.quest.id }.toSet() }

    return open.map { quest ->
      val entry = taken[quest.id]
      when {
        entry != null -> QuestView.accepted(entry)
        quest.posterMasterId == masterId -> QuestView.posted(quest, taken = quest.id in takenByOthers)
        else -> QuestView.offered(quest, taken = quest.id in takenByOthers)
      }
    }
  }

  /** The suggested level of every [origin] quest still taking work, for marking where there is work to take. */
  @Transactional(readOnly = true)
  fun openLevels(origin: QuestOrigin): List<Int> {
    return quests.findAllByOriginAndStatusIn(origin, QuestStatus.entries.filter { it.takesWork }).map { it.suggestedLevel }
  }

  /** How [masterId]'s log shows the quest, or null when it is not in that log. */
  @Transactional(readOnly = true)
  fun viewFor(masterId: Long, questId: Long): QuestView? {
    entries.findByMasterIdAndQuestId(masterId, questId)?.let { return QuestView.accepted(it) }

    return quests.findByIdOrNull(questId)
      ?.takeIf { it.posterMasterId == masterId && !it.posterCleared }
      ?.let { QuestView.posted(it, taken = it.assigned && entries.findAllByQuestId(it.id).isNotEmpty()) }
  }

  /** What [masterId] picked so far in a quest, in the order they picked it. Empty for a master not in it. */
  @Transactional(readOnly = true)
  fun choicesOf(masterId: Long, questId: Long): List<String> {
    return entries.findByMasterIdAndQuestId(masterId, questId)?.choices.orEmpty()
  }

  /** The masters who counted any work towards a shared objective of [questId]. */
  @Transactional(readOnly = true)
  fun contributorsOf(questId: Long): Set<Long> {
    return contributionsOf(questId).keys
  }

  /** How much each master who counted any work towards a shared objective of [questId] counted, in all. */
  @Transactional(readOnly = true)
  fun contributionsOf(questId: Long): Map<Long, Int> {
    return entries.findAllByQuestId(questId).associate { it.masterId to it.counts.sum() }.filterValues { it > 0 }
  }

  /** The masters whose logs show the quest: everyone who accepted it, and its poster. */
  @Transactional(readOnly = true)
  fun holdersOf(questId: Long): Set<Long> {
    val accepted = entries.findAllByQuestId(questId).map { it.masterId }
    val poster = quests.findByIdOrNull(questId)?.posterMasterId

    return (accepted + listOfNotNull(poster)).toSet()
  }

  @Scheduled(fixedDelay = 60 * 60 * 1000L)
  @Transactional
  fun deleteLongEnded() {
    if (!leases.holds(JobLeases.HOUSEKEEPING)) return

    val endedStatuses = QuestStatus.entries.filter { it.isEnded }
    val stale = quests.findAllByStatusInAndEndedAtBefore(endedStatuses, clock.instant().minus(config.endedKeptFor))
    if (stale.isEmpty()) {
      return
    }

    val ids = stale.map { it.id }
    events.publishEvent(QuestsDeletedEvent(ids))
    entries.deleteAllByQuestIdIn(ids)
    quests.deleteAll(stale)
    LOG.info { "Deleted ${ids.size} quests that ended more than ${config.endedKeptFor} ago" }
  }

  /** What the master counts in the stage it works on. */
  private fun trackedOf(entry: QuestLogEntry): TrackedObjectives {
    val quest = entry.quest
    if (!entry.takesWork) {
      return TrackedObjectives()
    }

    val current = quest.objectives.withIndex()
      .filter { (_, objective) -> objective.stage == entry.stage && objective.scope != ObjectiveScope.SHARED }
      .filter { (_, objective) -> entry.isFor(objective) }
    val kills = current.filter { it.value.kind == ObjectiveKind.KILL }.map { (index, objective) ->
      TrackedKill(
        questId = quest.id,
        objectiveIndex = index,
        speciesId = requireNotNull(objective.speciesId) { "Kill objective $index of quest ${quest.id} names no species" },
        area = objective.area,
        required = objective.required,
        deadline = quest.deadline,
        count = entry.counts[index],
      )
    }
    val deeds = current.mapNotNull { (index, objective) ->
      val deed = DEED_OF[objective.kind] ?: return@mapNotNull null
      TrackedDeed(
        questId = quest.id,
        objectiveIndex = index,
        deed = deed,
        target = requireNotNull(objective.target) { "Objective $index of quest ${quest.id} names no target" },
        needsFact = objective.needsFact,
        required = objective.required,
        deadline = quest.deadline,
        count = entry.counts[index],
      )
    }

    return TrackedObjectives(kills, deeds)
  }

  private fun <T> List<T>.replaced(index: Int, value: T): List<T> {
    return toMutableList().also { it[index] = value }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    val DEED_OF = mapOf(
      ObjectiveKind.EXAMINE to DeedFact.Deed.EXAMINED,
      ObjectiveKind.TALK to DeedFact.Deed.TALKED_TO,
    )
  }
}
