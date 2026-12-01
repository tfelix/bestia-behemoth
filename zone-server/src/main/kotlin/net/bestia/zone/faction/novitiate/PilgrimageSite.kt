package net.bestia.zone.faction.novitiate

import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.faction.envoy.EnvoyStand

/** Where the Novitiate's pilgrimage leads: to the priest of an Order's temple, or to its Envoy in another town. */
data class PilgrimageSite(
  val target: WorldTarget,
  /** The town of the Envoy, or the place the temple stands in. */
  val placeName: String,
  val isTemple: Boolean,
) {

  companion object {
    fun envoy(stand: EnvoyStand): PilgrimageSite {
      return PilgrimageSite(stand.target, stand.townName, isTemple = false)
    }

    fun temple(siteStructureId: Long, placeName: String): PilgrimageSite {
      return PilgrimageSite(WorldTarget.temple(siteStructureId), placeName, isTemple = true)
    }
  }
}
