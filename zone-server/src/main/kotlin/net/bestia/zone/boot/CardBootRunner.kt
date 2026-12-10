package net.bestia.zone.boot

import net.bestia.zone.cards.CardOrigins
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/** Loads where each card copy was found, so an inventory sync never asks the database. */
@Component
@Order(10)
class CardBootRunner(private val origins: CardOrigins) : CommandLineRunner {

  override fun run(vararg args: String?) {
    origins.restoreAll()
  }
}
