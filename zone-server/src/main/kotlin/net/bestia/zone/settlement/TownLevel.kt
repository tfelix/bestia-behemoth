package net.bestia.zone.settlement

/**
 * How far a player town has grown: it rises a level once its people funded it and its buildings are worth enough
 * points. Lose the points and it drops back; the funding stays. See the design docs' player settlements page.
 */
enum class TownLevel(val points: Double) {
  VILLAGE(0.0),
  TOWN(14.0),
  CITY(30.0);

  val next: TownLevel?
    get() = entries.getOrNull(ordinal + 1)

  companion object {
    /** The highest level up to [funded] whose points the town has now. */
    fun reached(funded: TownLevel, points: Double): TownLevel {
      return entries.last { it <= funded && points >= it.points }
    }
  }
}
