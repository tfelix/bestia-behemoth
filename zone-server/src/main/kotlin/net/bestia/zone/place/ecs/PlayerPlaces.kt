package net.bestia.zone.place.ecs

import org.springframework.stereotype.Service

/**
 * What a player's [Place] holds: the name [PlaceNameService] gives the point, plus whose Stronghold grounds it lies
 * on. The grounds stay out of [PlaceNameService.resolve] because its other callers only want the name.
 */
@Service
class PlayerPlaces(
  private val names: PlaceNameService,
  private val grounds: StrongholdGroundsOwners
) {
  /** See [PlaceNameService.version]. */
  val version: Long
    get() {
      return names.version
    }

  fun at(x: Long, y: Long): PlaceRef {
    return names.resolve(x, y).copy(strongholdGuildId = grounds.guildOwningGroundsAt(x, y) ?: 0L)
  }
}
