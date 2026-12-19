package net.bestia.zone.world.mana

/** A node's part in the mana field, which all nodes of a world share. */
interface ManaFieldShare {

  /** One node lets the field creep, leak and drain, and saves it. The others hold a copy. */
  fun keepsField(): Boolean

  /** Whether this node raises what the field causes at a place, in metres: one node tells a town, raises an omen. */
  fun actsAt(x: Double, y: Double): Boolean

  /** The keeper hands the field to the other nodes; they hand it the mana their play added. */
  fun exchange()

  companion object {
    /** A node that has the world to itself. */
    val ALONE = object : ManaFieldShare {
      override fun keepsField(): Boolean {
        return true
      }

      override fun actsAt(x: Double, y: Double): Boolean {
        return true
      }

      override fun exchange() {}
    }
  }
}
