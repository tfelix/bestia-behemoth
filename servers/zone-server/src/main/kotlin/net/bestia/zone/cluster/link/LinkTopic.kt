package net.bestia.zone.cluster.link

/** What a link message is about. It decides the receiver on the other node and the [stream] it travels on. */
enum class LinkTopic(val wireId: Int, val stream: LinkStream) {
  ECHO(1, LinkStream.CALLS),

  /** Gateway to sim node: what a client connection did. See `cluster.relay`. */
  CLIENT_CONNECTED(2, LinkStream.RELAY),
  CLIENT_IN(3, LinkStream.RELAY),
  CLIENT_DISCONNECTED(4, LinkStream.RELAY),

  /** Sim node to gateway: what goes to client connections. */
  CLIENT_OUT(5, LinkStream.RELAY),
  CLIENT_CLOSE(6, LinkStream.RELAY),

  /** A player's sim node to the node that owns a chunk the player sees, and what that node shows back. See `cluster.watch`. */
  CHUNK_WATCH(7, LinkStream.REPLICATION),
  CHUNK_VIEW_OUT(8, LinkStream.REPLICATION),

  /** The player's node tells its watches anew: the owner lets go of all it held for that node first. */
  CHUNK_WATCH_START_OVER(9, LinkStream.REPLICATION),

  /** A node to its neighbour: an entity near their border as it is now, and that it left the border. See `cluster.ghost`. */
  GHOST_IMAGE(10, LinkStream.REPLICATION),
  GHOST_GONE(11, LinkStream.REPLICATION),

  /** A node to the owner of an entity: the hits its own entities landed on the copy it holds. See `battle.ecs.damage`. */
  /** On the stream of the images: the image of the attacker goes first, so the owner knows who hit. */
  GHOST_HITS(12, LinkStream.REPLICATION),

  /** A node to the owner of an entity: an event about it, for everyone who watches it. See `cluster.ghost`. */
  GHOST_EVENT(13, LinkStream.REPLICATION),

  /** A node to the owner of an entity: what was left on the copy for the entity itself. See `cluster.ghost.OwedToOwner`. */
  /** On the stream of the images: the image of who gave it goes first. */
  GHOST_OWED(14, LinkStream.REPLICATION),

  /** A call: a node gives an entity to the node whose ground it stands on. See `cluster.handoff`. */
  HANDOFF(15, LinkStream.CALLS),

  /** A sim node to a gateway: this account plays here now. In the order of what the node sends the client. */
  CLIENT_MOVED(16, LinkStream.RELAY),

  /** Where a node's players stand near the ground of the node it is sent to. All of them, each time. */
  ANCHOR_POSITIONS(17, LinkStream.REPLICATION),

  /** What changed hands in the database, for the live bag of an entity the sending node does not simulate. */
  INVENTORY_PATCH(18, LinkStream.CALLS),

  /** The node that hosts a trade asks the node of the asked player to tie that player to it. A call. */
  TRADE_CLAIM(19, LinkStream.CALLS),

  /** The hosting node: the trade is over, the player is free again. */
  TRADE_RELEASE(20, LinkStream.CALLS),

  /** What a player does in a trade that another node hosts, sent to that node. */
  TRADE_COMMAND(21, LinkStream.CALLS),

  /** Which accounts play which master on the sending node: all of them, or what changed since the last message. */
  PLAYERS(22, LinkStream.REPLICATION),

  /** A component to set on, or take off, a master that is played on the node this is sent to. */
  MASTER_PATCH(23, LinkStream.CALLS),

  /** Takes an open invitation out of the node that made it, for the answer given on another node. A call. */
  INVITATION_TAKE(24, LinkStream.CALLS),

  /** Asks the node a party member plays on for what the party window shows of it. A call. */
  PARTY_MEMBER_LIVE(25, LinkStream.CALLS),

  /** A change to a registry that every node keeps whole in memory. */
  NODE_NEWS(26, LinkStream.CALLS),

  /** A question of the api-server, passed on to the node that simulates the asking account. A call. */
  BUS_REQUEST(27, LinkStream.CALLS),

  /** The creatures of world events and doom threats a node simulates. */
  EVENT_CREATURES(28, LinkStream.REPLICATION),

  /** Something the directing node wants done with such a creature, or on ground the receiver owns. A call. */
  EVENT_ORDER(29, LinkStream.CALLS),

  /** Where the masters of the sending node stand, for the node that directs the world's events. */
  MASTER_PLACES(30, LinkStream.REPLICATION),

  /** Asks whether the receiver takes cells, or tells it that the cell table now names it as their owner. A call. */
  CELLS_GIVEN(31, LinkStream.CALLS),

  /** Asks the node that owns a move group to give it to another node. A call, answered with what happened. */
  CELL_MOVE_ORDER(32, LinkStream.CALLS),

  /** How busy the sending node is, for the node that balances the ground. */
  NODE_LOAD(33, LinkStream.REPLICATION),

  /** How far the sending node heard the receiver's news, so the receiver need not keep them any longer. */
  NODE_NEWS_HEARD(34, LinkStream.CALLS),

  /** Asks which bestias of a master the receiver simulates, and what they do. A call. */
  BESTIAS_OF_MASTER(35, LinkStream.CALLS),

  /** An account that plays on the receiver got or lost a bestia on the sending node. */
  OWNED_BESTIAS_CHANGED(36, LinkStream.RELAY),

  /** Offers the session of a player who wants to drive an entity the receiver may simulate. A call. */
  SESSION_MOVE(37, LinkStream.CALLS),

  /** A player logs out, or left, while it drives a bestia away from its master, which the receiver may simulate. */
  MASTER_ORDER(38, LinkStream.RELAY),

  /** The master of an account that plays on the receiver logged out on the sending node. */
  PLAY_IS_OVER(39, LinkStream.RELAY),

  /** The sender gave up on a `SESSION_MOVE` it got no answer to: a receiver that took the session ends it. */
  SESSION_CANCEL(40, LinkStream.RELAY),

  /** Asks whether the receiver simulates a master, for a player that selects it or drives its bestia on the sender. */
  MASTER_HELD(41, LinkStream.CALLS);

  companion object {
    private val byWireId = entries.associateBy { it.wireId }

    fun ofWireId(wireId: Int): LinkTopic? {
      return byWireId[wireId]
    }
  }
}
