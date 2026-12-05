package net.bestia.zone.item.mining.deposit

import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component

/** Counts a body's generated ore blocks in the world as it is loaded now. Safe off the tick. */
@Component
class OreDepositCensus(
  private val worldService: WorldService,
) {

  fun count(deposit: OreDeposit): Long {
    val generated = worldService.generated

    return OreDepositCount(generated.config, generated.columns, generated.materializer::materialize).of(deposit)
  }
}
