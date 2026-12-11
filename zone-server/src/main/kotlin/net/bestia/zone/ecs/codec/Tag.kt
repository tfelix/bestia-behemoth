package net.bestia.zone.ecs.codec

/** The byte in front of every written value. Part of the format between nodes: append, never renumber. */
internal object Tag {
  const val NULL = 0
  const val BOOLEAN = 1
  const val BYTE = 2
  const val SHORT = 3
  const val INT = 4
  const val LONG = 5
  const val FLOAT = 6
  const val DOUBLE = 7
  const val CHAR = 8
  const val STRING = 9
  const val INSTANT = 10
  const val DURATION = 11
  const val ENUM = 12
  const val BOOLEANS = 13
  const val BYTES = 14
  const val INTS = 15
  const val LONGS = 16
  const val FLOATS = 17
  const val DOUBLES = 18
  const val LIST = 19
  const val SET = 20
  const val MAP = 21
  const val STRUCT = 22
  const val SINGLETON = 23
  const val COLOR = 24
}
