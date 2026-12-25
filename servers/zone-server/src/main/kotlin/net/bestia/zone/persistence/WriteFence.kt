package net.bestia.zone.persistence

/**
 * Says whether this process may still write and simulate. A node that cannot prove it holds its node id must not
 * write: another start of the same id may be loading the same rows.
 */
fun interface WriteFence {

  enum class State {
    OPEN,

    /** The proof is overdue. Writes wait; they go on when the proof is renewed. */
    PAUSED,

    /** Another start took the node id. Nothing of this process may be written any more. */
    LOST,
  }

  fun state(): State

  /** Whether the world stops too. It may run on for a while without its writes. */
  fun haltsWorld(): Boolean {
    return state() != State.OPEN
  }

  companion object {
    val OPEN = WriteFence { State.OPEN }
  }
}
