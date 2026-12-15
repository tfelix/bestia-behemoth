package net.bestia.zone.account.persistence

import net.bestia.zone.geometry.Vec3L

/** Where one player bestia stands, read without the rest of its row. */
data class PlayerBestiaPlace(
  val playerBestiaId: Long,
  val x: Long,
  val y: Long,
  val z: Long,
) {
  val position: Vec3L
    get() {
      return Vec3L(x, y, z)
    }
}
