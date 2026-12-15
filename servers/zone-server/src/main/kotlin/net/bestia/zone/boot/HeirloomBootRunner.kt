package net.bestia.zone.boot

import net.bestia.zone.heirloom.HeirloomItems
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/** Loads which copies are heirlooms, so naming one never asks the database. After the world is loaded. */
@Component
@Order(10)
class HeirloomBootRunner(private val items: HeirloomItems) : CommandLineRunner {

  override fun run(vararg args: String?) {
    items.restoreAll()
  }
}
