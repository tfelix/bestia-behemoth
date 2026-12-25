package net.bestia.zone.persistence

/** Names database work for the whole server, such as saving all wild creatures. See [AsyncJobExecutor]. */
data class ServerJobKey(val name: String)
