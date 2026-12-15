package net.bestia.zone.persistence

/**
 * Says whether this process may still change the world. A node that cannot prove it holds its node id must
 * neither simulate nor write: another start of the same id may be loading the same rows.
 */
fun interface WriteFence {

  enum class State {
    OPEN,

    /** The proof is overdue. Everything waits; it goes on when the proof is renewed. */
    PAUSED,

    /** Another start took the node id. Nothing of this process may be written any more. */
    LOST,
  }

  fun state(): State

  companion object {
    val OPEN = WriteFence { State.OPEN }
  }
}
