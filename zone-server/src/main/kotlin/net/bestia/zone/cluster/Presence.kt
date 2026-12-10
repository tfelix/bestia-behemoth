package net.bestia.zone.cluster

/**
 * Where the thing a saved row belongs to is, as one node sees it. A boot cleanup may delete a row only for
 * [GONE]: something that is merely not loaded here may live on another node.
 */
enum class Presence {
  HERE,
  ELSEWHERE,
  GONE,
}
