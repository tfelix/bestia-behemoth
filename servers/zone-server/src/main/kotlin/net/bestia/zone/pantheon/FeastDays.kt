package net.bestia.zone.pantheon

/** Whether a town keeps a feast on a given Bestia day, counted from the world's first day. */
interface FeastDays {

  fun isPatronFeast(settlement: Int, day: Long): Boolean

  companion object {
    /** For tests and for anything built before the calendar: no town ever feasts. */
    val NONE = object : FeastDays {
      override fun isPatronFeast(settlement: Int, day: Long): Boolean {
        return false
      }
    }
  }
}
