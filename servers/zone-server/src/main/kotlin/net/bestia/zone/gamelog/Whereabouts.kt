package net.bestia.zone.gamelog

import net.bestia.zone.geometry.Vec3L
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * Where each master was seen last, about a second old at most. Most of what is logged happens off the tick, where
 * nobody may ask the world for a position.
 */
@Component
class Whereabouts {
  private val lastSeenAt = ConcurrentHashMap<Long, Vec3L>()

  fun of(masterId: Long): Vec3L? {
    return lastSeenAt[masterId]
  }

  fun seen(masterId: Long, at: Vec3L) {
    lastSeenAt[masterId] = at
  }
}
