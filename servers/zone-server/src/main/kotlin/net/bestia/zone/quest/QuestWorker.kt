package net.bestia.zone.quest

import net.bestia.zone.util.PlayerBestiaId

/** One of a master's bestias doing a quest for it: what it earns is the bestia's, and the log names it. */
data class QuestWorker(val playerBestiaId: PlayerBestiaId, val name: String)
