package net.bestia.zone.economy.shop

/** The goods a [FixedPriceCounters] counter has only so many of. Tick thread only. */
interface FixedPriceStock {

  /** @return how many are left, or null for goods without a limit */
  fun left(itemId: Long): Int?

  fun sold(itemId: Long, amount: Int)
}
