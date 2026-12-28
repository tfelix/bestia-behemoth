package net.bestia.zone.util

/**
 * A hash for keys with a pattern in their bits, as snowflake ids and packed coordinates have. `Long.hashCode` keeps
 * the pattern, so such keys share buckets. This is the fmix64 finalizer of murmur3.
 */
fun mixedHash(key: Long): Int {
  var h = key
  h = (h xor (h ushr 33)) * (0xff51afd7ed558ccdUL).toLong()
  h = (h xor (h ushr 33)) * (0xc4ceb9fe1a85ec53UL).toLong()
  h = h xor (h ushr 33)
  return h.toInt()
}
