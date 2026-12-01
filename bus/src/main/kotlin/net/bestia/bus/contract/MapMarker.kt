package net.bestia.bus.contract

/**
 * One shape on the world map, the same for the game and the companion app. A marker with a [masterId] is that
 * master's alone; a [fogged] one shows only where its viewer has charted.
 *
 * [id] starts with its layer and a colon (`war-zone:3`), so a producer can replace its whole layer at once.
 */
data class MapMarker(
  val id: String,
  val style: MapMarkerStyle,
  val shape: MapShape,
  val label: String? = null,
  val fogged: Boolean = false,
  val masterId: Long? = null,
  val accountId: Long? = null,
) {

  /** A function, not a property, so it stays off the wire. */
  fun layer(): String {
    return id.substringBefore(':')
  }

  fun isVisibleTo(viewerMasterId: Long): Boolean {
    return masterId == null || masterId == viewerMasterId
  }
}
