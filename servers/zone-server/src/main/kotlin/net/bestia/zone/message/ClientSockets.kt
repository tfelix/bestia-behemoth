package net.bestia.zone.message

/**
 * The client connections this node itself holds. An account whose connection is on another node is reached
 * through that node, see `cluster.relay`.
 */
interface ClientSockets : OutMessageHandler, ConnectionTerminator {

  /**
   * Writes an envelope another node already encoded to the accounts connected here.
   *
   * @param skipBusy leave out a connection that is not writable, for a sender that sends again later
   * @return how many accounts it was written to
   */
  fun writeEncoded(accountIds: Collection<Long>, envelope: ByteArray, skipBusy: Boolean): Int
}
