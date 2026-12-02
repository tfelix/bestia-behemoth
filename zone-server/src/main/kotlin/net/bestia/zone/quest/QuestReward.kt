package net.bestia.zone.quest

/**
 * One thing a quest pays, as the log shows it. The source that made the quest pays it: the board from its pot, the
 * world from a town's treasury.
 */
data class QuestReward(
  val kind: Kind,
  val amount: Long,
  /** The item an [Kind.ITEM] reward gives. */
  val itemId: Long? = null,
) {

  init {
    require((kind == Kind.ITEM) == (itemId != null)) { "Only an item reward names an item: $this" }
  }

  enum class Kind {
    /** Coins for each unit handed in or each kill. */
    COINS_PER_UNIT,

    /** Coins once, when the work is done. */
    COINS,

    /** Experience when the work is done. An estimate: weariness and levies may take a share. */
    EXP,

    /** [amount] copies of an item. Only quests the world makes pay items. */
    ITEM,
  }
}
