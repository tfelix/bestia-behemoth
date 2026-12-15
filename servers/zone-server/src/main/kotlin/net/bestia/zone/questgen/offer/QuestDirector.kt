package net.bestia.zone.questgen.offer

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStatus
import net.bestia.zone.questgen.QuestPlanning
import net.bestia.zone.questgen.board.TownBoardPosts
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlan.State
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.questgen.seed.QuestSeedSource
import net.bestia.zone.townsfolk.ecs.TownsfolkIdentity
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import java.time.Clock
import org.springframework.transaction.annotation.Transactional

/**
 * Decides which plans are offered now. A town offers a few quests at a time, by its size, and a plan is only
 * offered while its cause is real. Off the tick.
 */
@Service
class QuestDirector(
  private val plans: StoredQuestPlanRepository,
  private val sources: List<QuestSeedSource>,
  private val sites: SettlementSiteIndex,
  private val offers: QuestOffers,
  private val quests: QuestService,
  private val planning: QuestPlanning,
  private val boards: TownBoardPosts,
  private val levels: TownQuestLevels,
  private val provinces: TownProvinces,
  private val config: QuestgenConfig,
  private val clock: Clock = Clock.systemUTC(),
  private val leases: JobLeases = JobLeases.ALL_HELD,
) {

  @Scheduled(fixedDelay = RUN_EVERY_MS, initialDelay = RUN_EVERY_MS)
  @Transactional
  fun run() {
    if (!leases.holds(JobLeases.DIRECTING)) {
      // Every node hands quests out from its own memory, so each reads what the directing node decided.
      offers.refresh()
      return
    }

    // A shortage or a new open story can come up at any time, so every round plans what is new first.
    planning.planNewSeeds()
    val expired = planAgainAfterDeadline()
    val withdrawn = withdrawWithoutCause()
    val offered = offerWithinBudget() + offerHeirlooms() + offerTempleNeeds()
    forgetFinishedHeirlooms()
    if (expired + withdrawn + offered > 0) {
      LOG.info { "Offered $offered quests, withdrew $withdrawn whose cause is gone, $expired ran out of time" }
    }
    offers.refresh()
  }

  /** Nobody finished in time, so the quest ends and its plan waits to be offered again while its cause is real. */
  private fun planAgainAfterDeadline(): Int {
    val overdue = plans.findAllByStateIn(listOf(State.OFFERED, State.RUNNING))
      .filter { plan -> plan.questId?.let(quests::expireIfOverdue) == true }
    overdue.forEach {
      it.questId = null
      // A cause of the live world is looked at anew, so its plan is made anew. A story of the history is the same as before.
      it.state = if (it.plan.seed.kind.isLive) State.ENDED else State.PLANNED
    }

    return overdue.size
  }

  /** A plan nobody took yet ends when its cause is gone. One that runs is ended by its own ending. */
  private fun withdrawWithoutCause(): Int {
    val real = sources.flatMap { it.seeds() }.map { it.identity }.toSet()
    // A quest about a cause that ends, such as a seal that cracks, goes with it even once it runs.
    val stale = plans.findAllByStateIn(listOf(State.PLANNED, State.OFFERED, State.RUNNING))
      .filter { it.state != State.RUNNING || it.plan.seed.kind.endsWithItsCause }
      .filterNot { it.plan.seed.identity in real }
    stale.forEach {
      // A request on the boards is a quest already. It is taken down with its cause.
      it.questId?.let { questId -> quests.end(questId, QuestStatus.WITHDRAWN) }
      it.state = State.ENDED
    }

    return stale.size
  }

  private fun offerWithinBudget(): Int {
    val live = plans.findAllByStateIn(listOf(State.OFFERED, State.RUNNING)).filterNot(::isOutsideBudget)
    val offeredPerTown = live.mapNotNull { townOf(it) }.groupingBy { it }.eachCount().toMutableMap()
    val provinceOfTown = HashMap<Int, Int?>()
    val racesPerProvince = live.filter(::isRace)
      .mapNotNull { plan -> townOf(plan)?.let { provinceOfTown.getOrPut(it) { provinces.provinceOf(it) } } }
      .groupingBy { it }
      .eachCount()
      .toMutableMap()

    // The best plans first, so a town with more plans than room offers its best.
    val waiting = plans.findAllByState(State.PLANNED).sortedWith(compareByDescending<StoredQuestPlan> { it.plan.score }.thenBy { it.id })
    val hardestPerTown = HashMap<Int, Int>()
    var offered = 0
    for (plan in waiting.filterNot(::isOutsideBudget)) {
      val town = townOf(plan) ?: continue
      if (offeredPerTown.getOrDefault(town, 0) >= budgetOf(town)) {
        continue
      }
      // A plan starts with one giver, so one that is too hard for its town waits. It is not offered elsewhere.
      if (plan.plan.suggestedLevel > hardestPerTown.getOrPut(town) { levels.hardestFor(town) }) {
        continue
      }

      val province = if (isRace(plan)) provinceOfTown.getOrPut(town) { provinces.provinceOf(town) } else null
      if (province != null && racesPerProvince.getOrDefault(province, 0) >= config.racesPerProvince) {
        continue
      }

      if (boards.isForBoard(plan) && !boards.post(plan)) {
        continue
      }
      plan.state = State.OFFERED
      offeredPerTown.merge(town, 1, Int::plus)
      province?.let { racesPerProvince.merge(it, 1, Int::plus) }
      offered++
    }

    return offered
  }

  /**
   * Every family's plan is open outside the town's budget, as long as its field is not too hard for the town.
   * Which families ask this week is the offers' business, see [HeirloomRotation].
   */
  private fun offerHeirlooms(): Int {
    val hardestPerTown = HashMap<Int, Int>()
    val fitting = plans.findAllByState(State.PLANNED).filter(HeirloomRotation::isHeirloom).filter { plan ->
      val town = townOf(plan) ?: return@filter false
      plan.plan.suggestedLevel <= hardestPerTown.getOrPut(town) { levels.hardestFor(town) }
    }
    fitting.forEach { it.state = State.OFFERED }

    return fitting.size
  }

  /** A temple asks on its own, outside the town's budget: one request at most, as a town has one temple. */
  private fun offerTempleNeeds(): Int {
    val posted = plans.findAllByState(State.PLANNED).filter(::isTempleNeed).filter(boards::post)
    posted.forEach { it.state = State.OFFERED }

    return posted.size
  }

  /** An heirloom quest never ends, so the masters who brought one home a while ago get the room in their log back. */
  private fun forgetFinishedHeirlooms() {
    val before = clock.instant().minus(config.heirloomKeptInLog)
    plans.findAllByState(State.RUNNING).filter(HeirloomRotation::isHeirloom).forEach { plan ->
      plan.questId?.let { quests.forgetFinishedBefore(it, before) }
    }
  }

  private fun isOutsideBudget(stored: StoredQuestPlan): Boolean {
    return HeirloomRotation.isHeirloom(stored) || isTempleNeed(stored)
  }

  private fun isTempleNeed(stored: StoredQuestPlan): Boolean {
    return stored.plan.seed.kind == QuestSeed.Kind.TEMPLE_NEED
  }

  private fun isRace(stored: StoredQuestPlan): Boolean {
    return stored.plan.seed.uniqueness == QuestSeed.Uniqueness.UNIQUE
  }

  private fun budgetOf(town: Int): Int {
    val people = sites.siteOf(town)?.population?.population ?: 0

    return config.offersPerTown + people / config.peoplePerExtraOffer
  }

  /** The town a plan starts in. Null for a plan that starts at a thing: nothing offers those yet. */
  private fun townOf(stored: StoredQuestPlan): Int? {
    val start = stored.plan.startsAt

    return when (start.kind) {
      WorldTarget.Kind.TOWNSFOLK -> TownsfolkIdentity.settlementOf(start.key.toLong())
      // A request on the boards counts against the town that asks, which is not always where it is done.
      WorldTarget.Kind.SETTLEMENT -> stored.plan.seed.askingTown ?: start.key.toInt()
      else -> null
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val RUN_EVERY_MS = 5 * 60 * 1000L
  }
}
