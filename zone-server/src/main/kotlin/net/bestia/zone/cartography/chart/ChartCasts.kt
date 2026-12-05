package net.bestia.zone.cartography.chart

import net.bestia.bnet.proto.OperationSuccessProto.OpSuccess
import net.bestia.zone.cartography.SurveyService
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.message.OperationErrorSMSG
import net.bestia.zone.message.OperationSuccessSMSG
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** What [MergeCharts] and [CopyChart] share: finding a chart in the caster's bag and writing the result. */
@Component
class ChartCasts(
  private val templates: ItemTemplateRegistry,
  private val asyncJobs: AsyncJobExecutor,
  private val surveys: SurveyService,
  private val messages: OutMessageProcessor,
) {

  /** Whether the live bag of [casterId] holds the chart [uniqueId]. Read-only, on the tick. */
  fun isHeld(world: World, casterId: EntityId, uniqueId: Long?): Boolean {
    if (uniqueId == null || uniqueId == 0L) return false
    val chartItemId = templates.idOf(ChartService.CHART_IDENTIFIER) ?: return false

    return world.get(casterId, Inventory::class)?.getItems()
      ?.any { it.uniqueId == uniqueId && it.itemId == chartItemId } == true
  }

  /**
   * Runs [write] off the tick, keyed on the master so two chart writes of one master never interleave, then shows
   * the new chart in the live bag in place of [consumed] and tells the player how it went.
   */
  fun writeOffTick(
    casterId: EntityId,
    accountId: Long,
    masterId: Long,
    consumed: List<Long>,
    write: () -> ChartService.Result,
  ) {
    asyncJobs.submit(masterId) {
      when (val result = write()) {
        is ChartService.Result.Refused -> messages.sendToPlayer(accountId, OperationErrorSMSG(result.error))
        is ChartService.Result.Ok -> {
          surveys.applyToLiveInventory(casterId, result, removedUniqueIds = consumed)
          messages.sendToPlayer(accountId, OperationSuccessSMSG(OpSuccess.CHART_WRITTEN))
        }
      }
    }
  }
}
