package net.bestia.zone.cards.match

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import net.bestia.bestiarium.BestiariumModule

/**
 * The card game's dealer, run from the table module that cargo builds in `bestiarium/crates/table`. The zone holds no
 * rules of its own: the module deals both decks and tells each master only what that master may see.
 *
 * One module holds every open match, each under an id the zone chooses. A module runs one call at a time, so every
 * call takes the table's lock.
 */
class CardTable(wasm: ByteArray) {

  private val module = BestiariumModule(wasm)
  private val json = jacksonObjectMapper()

  data class Rules(val name: String, val hash: String, val cardIds: List<Int>)

  data class Clock(val bankMs: Long, val incrementMs: Long)

  /** [refusal] names why the action was not taken, in the engine's words. */
  data class ActResult(val verdict: CardVerdict, val refusal: JsonNode?)

  /** The module answered with an error: the zone asked for something that cannot be. */
  class Failure(message: String) : RuntimeException(message)

  fun rules(): Rules {
    val answer = ask(mapOf("op" to "rules"))
    return Rules(answer["name"].asText(), answer["hash"].asText(), answer["cards"].map { it.asInt() })
  }

  fun deckProblems(deck: List<Int>): List<DeckProblem> {
    val answer = ask(mapOf("op" to "check_deck", "deck" to deck))
    return answer["problems"].map(::deckProblem)
  }

  /** [seed] decides the order of both decks, so it must come from a secure random source. */
  fun open(matchId: Long, decks: List<List<Int>>, seed: ByteArray, clock: Clock, nowMs: Long): CardVerdict {
    require(seed.size == SEED_BYTES) { "the seed has $SEED_BYTES bytes" }
    val answer = ask(
      mapOf(
        "op" to "open",
        "id" to matchId,
        "decks" to decks,
        "seed" to seed.joinToString("") { "%02x".format(it) },
        "clock" to mapOf("bank_ms" to clock.bankMs, "increment_ms" to clock.incrementMs),
        "now" to nowMs,
      ),
    )
    return verdict(answer["verdict"])
  }

  /** [action] is in the engine's JSON form. A hand card is named by its draw number only. */
  fun act(matchId: Long, seat: CardSeat, action: JsonNode, nowMs: Long): ActResult {
    val answer = ask(
      mapOf("op" to "act", "id" to matchId, "seat" to seat.engineName, "action" to action, "now" to nowMs),
    )
    val refusal = answer["refused"].takeUnless { it.isNull }
    return ActResult(verdict(answer["verdict"]), refusal)
  }

  /** What [seat] may see, in the engine's JSON form, with the moves since its last view. */
  fun view(matchId: Long, seat: CardSeat, nowMs: Long): JsonNode {
    return ask(mapOf("op" to "view", "id" to matchId, "seat" to seat.engineName, "now" to nowMs))
  }

  fun verdict(matchId: Long, nowMs: Long): CardVerdict {
    return verdict(ask(mapOf("op" to "verdict", "id" to matchId, "now" to nowMs))["verdict"])
  }

  fun close(matchId: Long) {
    ask(mapOf("op" to "close", "id" to matchId))
  }

  @Synchronized
  private fun ask(request: Map<String, Any>): JsonNode {
    val answer = json.readTree(module.call(json.writeValueAsString(request)))
    answer["error"]?.let { throw Failure("${it.asText()}: $answer") }
    return answer
  }

  // The engine writes a Rust enum as an object with one field named after the case, or as a bare string.
  private fun verdict(node: JsonNode): CardVerdict {
    node["running"]?.let { return CardVerdict.Running(seat(it["awaited"]), it["deadline_ms"].asLong()) }
    node["timed_out"]?.let { return CardVerdict.Won(seat(it).other(), byTimeout = true) }
    val outcome = node["finished"] ?: throw Failure("the table signs for both masters, so it finds no cheat: $node")
    val winner = outcome["won"] ?: return CardVerdict.Draw
    return CardVerdict.Won(seat(winner), byTimeout = false)
  }

  private fun deckProblem(node: JsonNode): DeckProblem {
    node["too_few_cards"]?.let { return DeckProblem.TooFewCards(it["cards"].asInt(), it["min"].asInt()) }
    node["too_many_copies"]?.let {
      return DeckProblem.TooManyCopies(it["card"].asInt(), it["copies"].asInt(), it["max"].asInt())
    }
    val unknown = node["unknown_card"] ?: throw Failure("an unknown deck problem: $node")
    return DeckProblem.UnknownCard(unknown["card"].asInt())
  }

  private fun seat(node: JsonNode): CardSeat {
    return CardSeat.ofEngineName(node.asText())
  }

  private fun CardSeat.other(): CardSeat {
    return if (this == CardSeat.FIRST) CardSeat.SECOND else CardSeat.FIRST
  }

  private companion object {
    const val SEED_BYTES = 32
  }
}
