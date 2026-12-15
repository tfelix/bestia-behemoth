package net.bestia.zone.postal.parcel

import kotlin.math.ceil
import kotlin.math.max

/** Gold sent by post: a pigeon cannot carry a bag of coin, so it carries a note the recipient cashes at any office. */
object PostNote {

  private const val FEE_RATE = 0.015

  /** 1.5% of [gold], rounded up like every fee and at least 1; nothing when no gold goes. */
  fun fee(gold: Long): Long {
    if (gold <= 0) return 0

    return max(1L, ceil(gold * FEE_RATE).toLong())
  }
}
