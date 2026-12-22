package net.bestia.zone.worldboss.agenda

/** What a world boss is about. A walk to the place belongs to the activity it is walking to. */
enum class BossActivity(
  /** Part of its day, so the next entry of its routine ends it. */
  val isRoutine: Boolean = false,
) {
  REST(isRoutine = true),
  PATROL(isRoutine = true),
  HUNT(isRoutine = true),
  FEED(isRoutine = true),

  /** Marching on a town, or wrecking one. */
  RAID,

  /** Going back to its lair after it broke off a fight or ended a raid. */
  RETURN,

  /** Resting until its wounds have closed, whatever the hour. */
  RECOVER,

  /** Out of the world for a while, after a death no player caused. */
  ABSENT,
}
