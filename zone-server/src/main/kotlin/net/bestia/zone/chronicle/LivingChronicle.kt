package net.bestia.zone.chronicle

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.ArtifactRecord
import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.core.EventKind
import net.bestia.worldgen.core.ThreadKind
import net.bestia.worldgen.core.ThreadRecord
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.chronicle.persistence.WorldFact
import net.bestia.zone.chronicle.persistence.WorldFactRepository
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.time.BestiaClock
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * The history of the world as it stands today: the generated chronicle, and on top of it what happened in play.
 * Ask this, not the generated chronicle, where something is now or which stories are still open. Off the tick:
 * every call reads or writes the database.
 */
@Service
class LivingChronicle(
  private val worldService: WorldService,
  private val facts: WorldFactRepository,
  private val clock: BestiaClock,
  private val events: ApplicationEventPublisher,
  private val holders: RelicHolders,
) {

  /** The master a fact is told of. */
  data class Doer(val masterId: Long, val name: String)

  /** Adds an entry to the history. [actors] has the subject first. Joins the caller's transaction. */
  @Transactional
  fun record(kind: EventKind, actors: List<Actor>, where: Vec2d? = null, by: Doer? = null): WorldFact {
    require(actors.isNotEmpty()) { "A $kind fact needs its subject" }

    val fact = facts.save(
      WorldFact(kind, actors, where?.x, where?.y, by?.masterId, by?.name, onDay = clock.now().absoluteDay)
    )
    events.publishEvent(WorldFactRecordedEvent(fact.id, kind, actors, by))

    return fact
  }

  @Transactional(readOnly = true)
  fun whereaboutsOf(artifact: Int): ArtifactWhereabouts {
    val record = chronicle().artifacts[artifact]
    val moves = facts.findAllBySubjectTypeAndSubjectIndexOrderById(ActorType.ARTIFACT, artifact)

    val lastKnown = moves.asReversed().firstNotNullOfOrNull { whereaboutsAfter(it) } ?: generatedWhereabouts(record)
    if (lastKnown !is ArtifactWhereabouts.WithMaster) {
      return lastKnown
    }
    // A taken relic changes hands without a fact: traded, sent by post, looted from a bestia. Its copy knows.
    val carrier = holders.holderOf(artifact) ?: return lastKnown

    return ArtifactWhereabouts.WithMaster(carrier.masterId, carrier.name)
  }

  /** The last of [kinds] play did to each subject of [type] it did one to, by the subject's index. */
  @Transactional(readOnly = true)
  fun lastOf(type: ActorType, kinds: Set<EventKind>): Map<Int, EventKind> {
    return facts.findAllBySubjectTypeOrderById(type).filter { it.kind in kinds }.associate { it.subjectIndex to it.kind }
  }

  /** Every story still open: those the history left, without the ones play ended, and those play opened. */
  @Transactional(readOnly = true)
  fun openThreads(): List<LivingThread> {
    val chronicle = chronicle()
    val lastMove = facts.findAllBySubjectTypeOrderById(ActorType.ARTIFACT)
      .filter { whereaboutsAfter(it) != null }
      .associateBy { it.subjectIndex }

    val lastFate = facts.findAllBySubjectTypeOrderById(ActorType.MONSTER).associateBy { it.subjectIndex }

    val settlingFacts = chronicle.threads.filter { it.kind in SETTLED_BY }.map { it.actors.first().type }.toSet()
      .associateWith { facts.findAllBySubjectTypeOrderById(it) }

    val untouched = chronicle.threads
      .filterNot { it.kind in ARTIFACT_THREADS && it.actors.first().index in lastMove }
      .filterNot { it.kind in BOSS_THREADS && it.actors.first().index in lastFate }
      .filterNot { isSettled(it, settlingFacts) }
      .map { LivingThread(it.kind, it.actors, sinceEvent = it.since) }
    val lostAgain = lastMove.values.mapNotNull { move -> lostAgain(move) }
    val reopened = lastMove.values.mapNotNull { move -> awayFromHome(chronicle, move) }
    val bosses = lastFate.values.mapNotNull { fate -> bossAfter(chronicle, fate) }

    return untouched + lostAgain + reopened + bosses
  }

  /** A story play can end once for good, such as an oath, is over when a fact about its subject ends it. */
  private fun isSettled(thread: ThreadRecord, settlingFacts: Map<ActorType, List<WorldFact>>): Boolean {
    val endings = SETTLED_BY[thread.kind] ?: return false
    val subject = thread.actors.first()

    return settlingFacts[subject.type].orEmpty().any { it.kind in endings && it.subjectIndex == subject.index }
  }

  /**
   * The story of a boss after what play did to it: one that was freed walks the world, one sealed again is held by
   * its old seal. A slain or caught boss has no story left.
   */
  private fun bossAfter(chronicle: Chronicle, fate: WorldFact): LivingThread? {
    val monster = chronicle.monsters[fate.subjectIndex]

    return when (fate.kind) {
      EventKind.MONSTER_AWOKE -> LivingThread(ThreadKind.BOSS_AT_LARGE, listOf(Actor(ActorType.MONSTER, monster.index)), sinceFact = fate.id)
      EventKind.MONSTER_SEALED -> LivingThread(
        ThreadKind.BOSS_SEALED, listOf(Actor(ActorType.MONSTER, monster.index), Actor(ActorType.SITE, monster.site)), sinceFact = fate.id,
      )
      else -> null
    }
  }

  /** A relic that was destroyed lies in its site again, and the search for it is open once more. */
  private fun lostAgain(move: WorldFact): LivingThread? {
    if (whereaboutsAfter(move) !is ArtifactWhereabouts.AtSite) {
      return null
    }

    return LivingThread(ThreadKind.ARTIFACT_LOST, move.actors, sinceFact = move.id)
  }

  /** A moved artifact is no longer lost. It is away while its home temple stands and does not keep it. */
  private fun awayFromHome(chronicle: Chronicle, move: WorldFact): LivingThread? {
    val record = chronicle.artifacts[move.subjectIndex]
    val home = record.homeTemple.takeIf { it >= 0 && !chronicle.settlements[it].isRuin } ?: return null
    if (whereaboutsAfter(move) == ArtifactWhereabouts.KeptAt(home)) {
      return null
    }

    val actors = listOf(Actor(ActorType.ARTIFACT, record.index), Actor(ActorType.SETTLEMENT, home))
    return LivingThread(ThreadKind.ARTIFACT_AWAY, actors, sinceFact = move.id)
  }

  /** Where the artifact was after [fact], or null when the fact did not move it. */
  private fun whereaboutsAfter(fact: WorldFact): ArtifactWhereabouts? {
    val keeper = fact.actors.firstOrNull { it.type == ActorType.SETTLEMENT }
    val takerId = fact.byMasterId

    return when {
      fact.kind in TAKEN_BY_A_MASTER && takerId != null ->
        ArtifactWhereabouts.WithMaster(takerId, fact.byMasterName ?: "")

      fact.kind == EventKind.ARTIFACT_ENSHRINED && keeper != null -> ArtifactWhereabouts.KeptAt(keeper.index)
      fact.kind == EventKind.ARTIFACT_LOST -> fact.actors.firstOrNull { it.type == ActorType.SITE }
        ?.let { ArtifactWhereabouts.AtSite(it.index) } ?: ArtifactWhereabouts.Unknown
      else -> null
    }
  }

  private fun generatedWhereabouts(record: ArtifactRecord): ArtifactWhereabouts {
    return when {
      record.holder >= 0 -> ArtifactWhereabouts.WithFigure(record.holder)
      record.keptAt >= 0 -> ArtifactWhereabouts.KeptAt(record.keptAt)
      record.restingSite >= 0 -> ArtifactWhereabouts.AtSite(record.restingSite)
      else -> ArtifactWhereabouts.Unknown
    }
  }

  private fun chronicle(): Chronicle {
    return worldService.generated.world.chronicle
  }

  private companion object {
    val ARTIFACT_THREADS = setOf(ThreadKind.ARTIFACT_LOST, ThreadKind.ARTIFACT_AWAY)

    val BOSS_THREADS = setOf(ThreadKind.BOSS_SEALED, ThreadKind.BOSS_AT_LARGE)

    /** The facts that end a story for good, written about the story's first actor. */
    val SETTLED_BY = mapOf(
      ThreadKind.VENGEANCE_UNFULFILLED to setOf(EventKind.VENGEANCE_FULFILLED, EventKind.VENGEANCE_FORGIVEN),
      ThreadKind.HOUSE_WITHOUT_HEIR to setOf(EventKind.HOUSE_CLAIMED),
      ThreadKind.CULT_PERSECUTED to setOf(EventKind.CULT_SPREAD, EventKind.CULT_WIPED_OUT),
      ThreadKind.FORGOTTEN_GOD to setOf(EventKind.GOD_REMEMBERED),
    )

    /** Dug up, or carried out of the temple box of a town that kept it. */
    val TAKEN_BY_A_MASTER = setOf(EventKind.ARTIFACT_TAKEN, EventKind.ARTIFACT_PLUNDERED)
  }
}
