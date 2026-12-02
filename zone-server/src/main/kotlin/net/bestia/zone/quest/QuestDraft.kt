package net.bestia.zone.quest

import java.time.Duration
import java.time.Instant
import net.bestia.zone.text.TextRef

/** What a source hands [QuestService.create]. The quest is its data; there is no definition behind it. */
data class QuestDraft(
  val origin: QuestOrigin,
  val title: TextRef,
  val suggestedLevel: Int,
  val deadline: Instant,
  val objectives: List<QuestObjective>,
  val rewards: List<QuestReward>,
  val poster: Poster? = null,
  /** Who asks, for a quest no master posted: the name of a town. */
  val issuer: String? = null,
  /** One master at a time: see [QuestService.assign]. */
  val assigned: Boolean = false,
  /** The coins an assigned quest takes from its master as a pledge. The source holds them. */
  val stake: Long = 0,
  /** How long the master of an assigned quest has, from the moment it takes it. */
  val jobTime: Duration? = null,
) {

  init {
    require(assigned == (jobTime != null)) { "An assigned quest, and only one, needs a job time" }
    require(stake >= 0 && (assigned || stake == 0L)) { "Only an assigned quest takes a stake" }
    val stages = objectives.map { it.stage }.toSortedSet()
    require(stages == (0 until stages.size).toSortedSet()) { "Stages must count up from 0 without a gap: $stages" }
    // A master moves on when its own counts are met. One shared counter would have to move every signer at once.
    require(stages.size == 1 || objectives.all { it.scope == ObjectiveScope.PERSONAL }) {
      "A quest with stages takes personal objectives only"
    }
    objectives.filter { it.kind == ObjectiveKind.EXAMINE || it.kind == ObjectiveKind.TALK }.forEach {
      require(it.target != null && it.text != null && it.scope == ObjectiveScope.PERSONAL) {
        "$it needs a target and a text, and is personal"
      }
    }
    objectives.filter { it.kind == ObjectiveKind.BRING }.forEach {
      require(it.itemId != null && it.target != null && it.text != null) { "$it needs an item, a target and a text" }
    }
    objectives.filter { it.kind == ObjectiveKind.DECIDE }.forEach {
      require(it.text != null && it.required == 1 && it.scope == ObjectiveScope.PERSONAL) {
        "$it needs a text, is met by one pick and is personal"
      }
      require(it.choices.size >= 2 && it.choices.distinctBy { choice -> choice.id }.size == it.choices.size) {
        "$it needs two or more choices with ids of their own"
      }
    }
    objectives.filter { it.afterChoice != null }.forEach { branch ->
      val offeredEarlier = objectives.filter { it.stage < branch.stage }.flatMap { it.choices }.map { it.id }
      require(branch.afterChoice in offeredEarlier) { "$branch follows a choice no earlier stage offers" }
    }
  }

  data class Poster(val masterId: Long, val name: String)
}
