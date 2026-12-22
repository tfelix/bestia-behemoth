package net.bestia.api.rest

import net.bestia.api.auth.WebClientAuthFilter.Companion.ACCOUNT_ID
import net.bestia.api.bus.ZoneClient
import net.bestia.bus.contract.ZoneAnswer
import net.bestia.bus.contract.ZoneQuery
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestAttribute
import org.springframework.web.bind.annotation.RestController

/** What is told of the world that ended last, and of what one master did in it. */
@RestController
class RecapController(private val zone: ZoneClient) {

  @GetMapping("/v1/web-client/masters/{masterId}/recap")
  fun recap(@RequestAttribute(ACCOUNT_ID) accountId: Long, @PathVariable masterId: Long): ZoneAnswer.Recap {
    return zone.ask(accountId, ZoneQuery.Recap(masterId)).answerOrThrow<ZoneAnswer.Recap>()
  }
}
