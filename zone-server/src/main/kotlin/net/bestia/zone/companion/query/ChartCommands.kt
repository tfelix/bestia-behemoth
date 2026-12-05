package net.bestia.zone.companion.query

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.bus.contract.BusReply
import net.bestia.bus.contract.BusReply.Status
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import net.bestia.zone.account.persistence.LearnedSkillRepository
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.cartography.SurveyService
import net.bestia.zone.cartography.chart.ChartService
import net.bestia.zone.casting.ReagentPayment
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.master.skill.AutoLearnedSkills
import net.bestia.zone.message.AccountTaskExecutor
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.skill.persistence.SkillReagent
import net.bestia.zone.skill.persistence.SkillRepository
import net.bestia.zone.skill.persistence.findByIdentifier
import net.bestia.zone.skill.tree.MasterSkillTreeRegistry
import org.springframework.stereotype.Service

/**
 * Merges and copies charts from the companion app, by the rules of the casts in the game but without a cast bar:
 * the master may not be in the world to stand through one. Merging needs nothing; copying needs Copy Chart and takes
 * its paper and ink. Writes run in the account's inbox, so they are ordered with what the game client sends.
 */
@Service
class ChartCommands(
  private val owned: OwnedMasters,
  private val charts: ChartService,
  private val surveys: SurveyService,
  private val skills: SkillRepository,
  private val learnedSkills: LearnedSkillRepository,
  private val tree: MasterSkillTreeRegistry,
  private val reagentPayment: ReagentPayment,
  private val inventoryService: InventoryService,
  private val world: WorldView,
  private val inbox: AccountTaskExecutor,
) {

  fun merge(correlationId: String, accountId: Long, query: ZoneQuery.MergeCharts): BusReply {
    return inInbox(correlationId, accountId) {
      val master = owned.find(accountId, query.masterId) ?: return@inInbox notFound(correlationId)
      val result = charts.merge(master.id, query.firstUniqueId, query.secondUniqueId)

      answer(correlationId, master, result, consumed = listOf(query.firstUniqueId, query.secondUniqueId))
    }
  }

  fun copy(correlationId: String, accountId: Long, query: ZoneQuery.CopyChart): BusReply {
    return inInbox(correlationId, accountId) {
      val master = owned.find(accountId, query.masterId) ?: return@inInbox notFound(correlationId)
      val copyChart = skills.findByIdentifier(SkillId.M_COPY_CHART) ?: return@inInbox refused(correlationId, NOT_LEARNED)
      if (!knowsCopyChart(master, copyChart.id)) return@inInbox refused(correlationId, NOT_LEARNED)
      // Before paying, so a chart that is not there costs nothing.
      if (inventoryService.heldInstance(master.id, query.uniqueId) == null) {
        return@inInbox refused(correlationId, OpError.CHART_NOT_FOUND)
      }
      if (!payReagents(master, copyChart.mechanics.reagents)) return@inInbox refused(correlationId, OpError.SKILL_MISSING_REAGENT)

      answer(correlationId, master, charts.copy(master.id, query.uniqueId), consumed = emptyList())
    }
  }

  private fun answer(correlationId: String, master: Master, result: ChartService.Result, consumed: List<Long>): BusReply {
    return when (result) {
      is ChartService.Result.Refused -> refused(correlationId, result.error)
      is ChartService.Result.Ok -> {
        if (master.entityId != 0L) surveys.applyToLiveInventory(master.entityId, result, removedUniqueIds = consumed)
        BusReply.ok(correlationId, ZoneAnswer.Done)
      }
    }
  }

  /** Worked out from the prerequisites like every auto-learned skill, on the live levels while the master plays. */
  private fun knowsCopyChart(master: Master, skillId: Long): Boolean {
    val node = tree.findBySkillId(skillId) ?: return false
    val live = world.modify(master.entityId) { id -> get(id, KnownSkills::class)?.levels() }
    val levels = live ?: learnedSkills.findAllByMasterId(master.id).associate { it.skill.id to it.level }

    return AutoLearnedSkills.levelOf(node, levels) > 0
  }

  /** From the live inventory while the master is in the world, as a cast pays; from the database otherwise. */
  private fun payReagents(master: Master, reagents: List<SkillReagent>): Boolean {
    val paidLive = world.modify(master.entityId) { id -> reagentPayment.pay(this, id, reagents) }

    return paidLive ?: inventoryService.consumeAll(master.id, reagents.map { it.itemId to it.amount })
  }

  private fun refused(correlationId: String, error: OpError): BusReply = refused(correlationId, error.name)

  private fun refused(correlationId: String, reason: String): BusReply {
    return BusReply.of(correlationId, Status.INVALID, reason)
  }

  private fun notFound(correlationId: String): BusReply {
    return BusReply.of(correlationId, Status.NOT_FOUND)
  }

  /** Never lets [work] throw: a failure in an account's inbox closes that account's game connection. */
  private fun inInbox(correlationId: String, accountId: Long, work: () -> BusReply): BusReply {
    var reply = notFound(correlationId)
    inbox.onIo(accountId) {
      reply = try {
        work()
      } catch (e: Exception) {
        LOG.error(e) { "Chart order of account $accountId failed" }
        BusReply.of(correlationId, Status.BUSY, "internal error")
      }
    }.join()

    return reply
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    /** The master does not know Copy Chart: the game never gets that far, so it has no OpError of its own. */
    const val NOT_LEARNED = "SKILL_NOT_LEARNED"
  }
}
