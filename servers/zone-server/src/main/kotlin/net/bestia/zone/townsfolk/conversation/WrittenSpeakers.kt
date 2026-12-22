package net.bestia.zone.townsfolk.conversation

import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId

/**
 * Characters with lines written for them alone, unlike townsfolk, whose words follow from their town and trade.
 * Implemented by the slice that owns them, above the townsfolk.
 */
interface WrittenSpeakers {

  fun knows(target: EntityId): Boolean

  /** Answers [topicId], or [Topics.ROOT] to open. Asked only for a [target] it knows, in talking range. */
  fun answer(accountId: AccountId, target: EntityId, topicId: Int)
}
