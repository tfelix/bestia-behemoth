package net.bestia.zone.session

import net.bestia.zone.BestiaEvent

/**
 * The account plays on another node from now on. Its connection stays open, so this is no disconnect: what a
 * node keeps per account and cannot send along is ended here.
 */
class AccountLeftNodeEvent(source: Any, val accountId: Long) : BestiaEvent(source)
