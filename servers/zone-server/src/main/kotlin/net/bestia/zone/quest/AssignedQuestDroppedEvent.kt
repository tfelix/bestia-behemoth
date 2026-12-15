package net.bestia.zone.quest

/**
 * The master who took an assigned quest gave it up while it still ran. Published inside the transaction that ends
 * the quest, so the source that holds the stake settles it in the same change.
 */
data class AssignedQuestDroppedEvent(val questId: Long, val masterId: Long)
