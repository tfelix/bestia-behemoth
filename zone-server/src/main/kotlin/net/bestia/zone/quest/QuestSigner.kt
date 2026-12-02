package net.bestia.zone.quest

import net.bestia.zone.util.PlayerBestiaId

/** Who signed a quest: a master, or with [workerBestiaId] one of its bestias working it in its own name. */
data class QuestSigner(val masterId: Long, val workerBestiaId: PlayerBestiaId? = null)
