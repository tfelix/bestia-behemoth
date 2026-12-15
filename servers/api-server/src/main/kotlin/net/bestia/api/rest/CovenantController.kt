package net.bestia.api.rest

import net.bestia.api.auth.WebClientAuthFilter.Companion.ACCOUNT_ID
import net.bestia.api.bus.ZoneClient
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestAttribute
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** The Covenant Watch: how the three Orders do in this Covenant week, public like the bars in the game. */
@RestController
@RequestMapping("/v1/web-client/covenant")
class CovenantController(private val zone: ZoneClient) {

  /** [order] is CHAOS, ETERNITY or CIRCLE; [lastWeek] FOOTHOLD, MISSED, MET or EXCEEDED, null before the first. */
  data class CovenantBar(val order: String, val score: Long, val quota: Long, val lastWeek: String?, val advantagePoints: Int)

  /** In the [foothold] every quota is 0. [circleOpposes] is null while the Circle opposes nobody. */
  data class CovenantWatch(
    val week: Int,
    val foothold: Boolean,
    val bars: List<CovenantBar>,
    val circleOpposes: String?,
    val ascendant: List<String>,
  )

  @GetMapping
  fun covenant(@RequestAttribute(ACCOUNT_ID) accountId: Long): CovenantWatch {
    val data = zone.ask(accountId, ZoneQuery.Covenant).answerOrThrow<ZoneAnswer.CovenantData>()

    return CovenantWatch(
      data.week,
      data.foothold,
      data.bars.map { CovenantBar(it.order, it.score, it.quota, it.lastWeek, it.advantagePoints) },
      data.circleOpposes,
      data.ascendant,
    )
  }
}
