package net.bestia.loadtest.play

import net.bestia.protocol.Vec3OuterClass.Vec3
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.random.Random

/** Fights one wild creature after another on a hunting ground around the start point, and picks up what they drop. */
class Hunting(
  private val avatar: Avatar,
  private val start: Vec3,
  private val fleet: FleetKnowledge,
  private val counters: ActivityCounters,
  private val random: Random
) : Activity {

  private var ground = pickGround()
  private var failedWalks = 0

  override fun act() {
    if (avatar.metresTo(ground) > GROUND_RADIUS) {
      travelToGround()
      return
    }
    val prey = nextPrey()
    if (prey == null) {
      counters.count("hunt: nothing to fight")
      avatar.strollAround(ground, STROLL_RADIUS)
      Thread.sleep(SEARCH_PAUSE_MILLIS)
      return
    }
    try {
      fight(prey)
    } finally {
      fleet.releasePrey(prey.id)
    }
    avatar.drinkWhenHurt()
  }

  /** The same bot always gets the same ground, so every run puts the hunters into the same places. */
  private fun pickGround(): Vec3 {
    val angle = random.nextDouble(2 * PI)
    val distance = random.nextDouble(NEAREST_GROUND, FARTHEST_GROUND)
    return Tiles.at(start.x + (cos(angle) * distance).roundToLong(), start.y + (sin(angle) * distance).roundToLong(), start.z)
  }

  /** One walk towards the ground. Whatever strikes on the way is fought first. */
  private fun travelToGround() {
    counters.count("hunt: walks to the ground")
    val before = avatar.metresTo(ground)
    avatar.walkTo(ground)
    val deadline = System.nanoTime() + WALK_NANOS
    do {
      Thread.sleep(WALK_LOOK_MILLIS)
      avatar.attacker?.takeIf { it.isWildCreature }?.let {
        fight(it)
        return
      }
    } while (avatar.isWalking && System.nanoTime() < deadline && !avatar.isDead)

    val gotCloser = avatar.metresTo(ground) < before - 1
    failedWalks = if (gotCloser) 0 else failedWalks + 1
    if (failedWalks >= WALKS_BEFORE_NEW_GROUND) {
      counters.count("hunt: new ground")
      failedWalks = 0
      ground = pickGround()
    }
  }

  private fun nextPrey(): SeenEntity? {
    avatar.attacker?.takeIf { it.isWildCreature && fleet.claimPrey(it.id) }?.let { return it }
    return avatar.seen.near(avatar.tile, SIGHT) { it.isWildCreature && it.level <= STRONGEST_PREY }.firstOrNull { fleet.claimPrey(it.id) }
  }

  private fun fight(prey: SeenEntity) {
    var lastSeenAt = prey.tile ?: return
    val deadline = System.nanoTime() + FIGHT_NANOS
    var lastOrder = 0L
    counters.count("hunt: fights")
    while (System.nanoTime() < deadline && !avatar.isDead && avatar.seen.isInView(prey.id)) {
      lastSeenAt = prey.tile ?: lastSeenAt
      val distance = avatar.metresTo(lastSeenAt)
      if (distance >= MELEE_REACH) {
        if (!isHeadingFor(lastSeenAt)) avatar.walkTo(lastSeenAt, stopWithin = 1)
        // Setting off called the attack off.
        lastOrder = 0
      } else if (System.nanoTime() - lastOrder > ORDER_EVERY_NANOS) {
        avatar.attack(prey)
        lastOrder = System.nanoTime()
      }
      avatar.drinkWhenHurt()
      Thread.sleep(FIGHT_LOOK_MILLIS)
    }
    if (avatar.seen.wasKilled(prey.id)) {
      counters.count("hunt: kills")
      Thread.sleep(LOOT_APPEARS_MILLIS)
      pickUpAround(lastSeenAt)
    } else {
      counters.count("hunt: fights given up")
    }
  }

  private fun isHeadingFor(target: Vec3): Boolean {
    val destination = avatar.destination ?: return false
    return Tiles.metresBetween(destination, target) < MELEE_REACH
  }

  private fun pickUpAround(place: Vec3) {
    for (item in avatar.seen.near(place, LOOT_RADIUS) { it.isLootFor(avatar.accountId) }.take(MOST_LOOT)) {
      if (!avatar.approach(item, within = 1)) {
        continue
      }
      avatar.pickUp(item)
      counters.count(if (disappears(item)) "loot: picked up" else "loot: left lying")
    }
  }

  private fun disappears(item: SeenEntity): Boolean {
    repeat(LOOT_CHECKS) {
      Thread.sleep(LOOT_CHECK_MILLIS)
      if (!avatar.seen.isInView(item.id)) {
        return true
      }
    }
    return false
  }

  private companion object {
    const val NEAREST_GROUND = 20.0
    const val FARTHEST_GROUND = 240.0
    const val GROUND_RADIUS = 60.0
    const val STROLL_RADIUS = 30L
    const val SIGHT = 60.0
    const val STRONGEST_PREY = 8
    const val MELEE_REACH = 2.0
    const val LOOT_RADIUS = 6.0
    const val MOST_LOOT = 5
    const val WALKS_BEFORE_NEW_GROUND = 3
    const val SEARCH_PAUSE_MILLIS = 3_000L
    const val WALK_LOOK_MILLIS = 500L
    const val FIGHT_LOOK_MILLIS = 300L
    const val LOOT_APPEARS_MILLIS = 600L
    const val LOOT_CHECKS = 6
    const val LOOT_CHECK_MILLIS = 250L
    val WALK_NANOS = TimeUnit.SECONDS.toNanos(30)
    val FIGHT_NANOS = TimeUnit.SECONDS.toNanos(45)
    val ORDER_EVERY_NANOS = TimeUnit.SECONDS.toNanos(2)
  }
}
