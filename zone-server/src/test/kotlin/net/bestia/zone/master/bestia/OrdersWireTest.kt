package net.bestia.zone.master.bestia

import net.bestia.bnet.proto.SetBestiaAiConfigCmsgProto.SetBestiaAiConfigCMSG.GatherFilter as WireGatherFilter
import net.bestia.bnet.proto.SetBestiaAiConfigCmsgProto.SetBestiaAiConfigCMSG.Job
import net.bestia.zone.ai.profile.AiConfig
import net.bestia.zone.ai.profile.BestiaJob
import net.bestia.zone.ai.profile.Courage
import net.bestia.zone.ai.profile.GatherFilter
import net.bestia.zone.ai.profile.OrderOverrides
import net.bestia.zone.ai.profile.OrderRule
import net.bestia.zone.ai.profile.TransportRoute
import net.bestia.zone.item.care.CareItems
import net.bestia.zone.prop.GatherCategory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class OrdersWireTest {

  @Test
  fun `a preset's sheet reads back as the same orders`() {
    val orders = AiConfig(
      BestiaJob.GATHER, Courage.BOLD, BestiaJob.CRAFT,
      OrderOverrides(retreatBelowHealthPct = 0, areaRadius = 20),
      listOf(OrderRule(OrderRule.Condition.NIGHT, null, OrderRule.Action.REST_AT_HOME)),
      areaPlaceId = 11,
      chestPlaceId = 12,
      careItems = CareItems(neverUse = listOf(46, 58), alsoUse = listOf(3)),
      gatherFilter = GatherFilter(skip = setOf(GatherCategory.TREE, GatherCategory.PLANT), onlyItems = listOf(32, 142)),
      route = TransportRoute(1, 2, carry = listOf(59), keepItemId = 46, keepAmount = 10, leaveWhen = TransportRoute.LeaveWhen.ANY),
    )

    assertEquals(orders, OrdersWire.ordersFrom(OrdersWire.sheetOf(orders)))
  }

  @Test
  fun `every rule the server knows travels to the clients and back`() {
    val every = OrderRule.Condition.entries.flatMap { condition ->
      val threshold = if (condition.takesThreshold) 30 else null
      condition.actions.map { OrderRule(condition, threshold, it) }
    }

    assertEquals(every, OrdersWire.rulesFrom(OrdersWire.rulesTo(every)))
  }

  @Test
  fun `a sheet with more than eight care items is refused`() {
    val tooMany = AiConfig(BestiaJob.REST, careItems = CareItems(alsoUse = (1L..9L).toList()))

    assertNull(OrdersWire.ordersFrom(OrdersWire.sheetOf(tooMany)))
  }

  @Test
  fun `a sheet that skips a gather category this server does not know is refused`() {
    val unknown = WireGatherFilter.newBuilder().addSkip(WireGatherFilter.GatherCategory.GATHER_CATEGORY_UNSPECIFIED)
    val sheet = OrdersWire.sheetOf(AiConfig(BestiaJob.GATHER)).toBuilder().setGatherFilter(unknown).build()

    assertNull(OrdersWire.ordersFrom(sheet))
  }

  @Test
  fun `a sheet whose fallback the main job cannot take is refused`() {
    val sheet = OrdersWire.sheetOf(AiConfig(BestiaJob.GUARD)).toBuilder().setFallbackJob(Job.GATHER).build()

    assertNull(OrdersWire.ordersFrom(sheet))
  }
}
