package net.bestia.zone.master.status

/** Status points a player spends on its master from another node, where it drives a bestia. */
class StatusPointsDue(val accountId: Long, val investments: List<StatusPointInvestment>)
