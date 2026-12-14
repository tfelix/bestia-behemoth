package net.bestia.zone.cards.match

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.JsonNodeFactory
import com.fasterxml.jackson.databind.node.ObjectNode
import net.bestia.bnet.proto.CardActionProto.CardAction
import net.bestia.bnet.proto.CardActionProto.CardGuardOrder
import net.bestia.bnet.proto.CardActionProto.CardTarget
import net.bestia.bnet.proto.CardMatchViewSmsgProto.CardElement
import net.bestia.bnet.proto.CardMatchViewSmsgProto.CardMatchViewSMSG as View
import net.bestia.bnet.proto.CardMatchViewSmsgProto.CardPhase
import net.bestia.bnet.proto.CardActionProto.CardSeat as WireSeat

/**
 * Translates between the typed card match messages and the engine's JSON. The engine writes a Rust enum as a bare
 * string for a case without data, and as an object with one field named after the case otherwise.
 */
object CardMatchWire {

  private val nodes = JsonNodeFactory.instance

  /** Null for an action without a case: an old or broken client. */
  fun toEngine(action: CardAction): JsonNode? {
    return when (action.actionCase) {
      CardAction.ActionCase.KEEP -> nodes.textNode("keep")
      CardAction.ActionCase.MULLIGAN -> nodes.textNode("mulligan")
      CardAction.ActionCase.PASS -> nodes.textNode("pass")
      CardAction.ActionCase.PAY_UPKEEP -> nodes.textNode("pay_upkeep")
      CardAction.ActionCase.SKIP_UPKEEP -> nodes.textNode("skip_upkeep")
      CardAction.ActionCase.CONCEDE -> nodes.textNode("concede")
      CardAction.ActionCase.CHANNEL -> case("channel") { put("source", action.channel.source) }
      CardAction.ActionCase.PLAY_WELLSPRING -> case("play_wellspring") {
        put("position", action.playWellspring.position)
        put("card", action.playWellspring.cardRulesId)
      }

      CardAction.ActionCase.INVOKE -> case("invoke") {
        put("position", action.invoke.position)
        put("card", action.invoke.cardRulesId)
        set<JsonNode>("target", target(action.invoke.target.takeIf { action.invoke.hasTarget() }))
        put("x", action.invoke.x)
      }

      CardAction.ActionCase.ACTIVATE -> case("activate") {
        put("source", action.activate.source)
        put("ability", action.activate.ability)
        set<JsonNode>("target", target(action.activate.target.takeIf { action.activate.hasTarget() }))
      }

      CardAction.ActionCase.FORM_PACK -> case("form_pack") {
        put("front", action.formPack.front)
        put("behind", action.formPack.behind)
      }

      CardAction.ActionCase.ATTACK -> case("attack") {
        putArray("attackers").apply { action.attack.attackersList.forEach { add(it) } }
      }

      CardAction.ActionCase.GUARD -> case("guard") {
        putArray("guards").apply {
          action.guard.guardsList.forEach { addObject().put("guard", it.guard).put("attacker", it.attacker) }
        }
      }

      CardAction.ActionCase.DISCARD -> case("discard") {
        put("position", action.discard.position)
        put("card", action.discard.cardRulesId)
      }

      CardAction.ActionCase.MILL -> case("mill") {
        put("position", action.mill.position)
        put("card", action.mill.cardRulesId)
      }

      CardAction.ActionCase.ARRANGE -> case("arrange") {
        putArray("top").apply { action.arrange.topList.forEach { add(it) } }
        putArray("bottom").apply { action.arrange.bottomList.forEach { add(it) } }
      }

      CardAction.ActionCase.ACTION_NOT_SET, null -> null
    }
  }

  fun fromEngine(action: JsonNode): CardAction {
    val builder = CardAction.newBuilder()
    if (action.isTextual) {
      when (action.asText()) {
        "keep" -> builder.setKeep(CardAction.Keep.getDefaultInstance())
        "mulligan" -> builder.setMulligan(CardAction.Mulligan.getDefaultInstance())
        "pass" -> builder.setPass(CardAction.Pass.getDefaultInstance())
        "pay_upkeep" -> builder.setPayUpkeep(CardAction.PayUpkeep.getDefaultInstance())
        "skip_upkeep" -> builder.setSkipUpkeep(CardAction.SkipUpkeep.getDefaultInstance())
        "concede" -> builder.setConcede(CardAction.Concede.getDefaultInstance())
        else -> throw CardTable.Failure("an unknown action: $action")
      }
      return builder.build()
    }

    val (name, data) = action.properties().single()
    when (name) {
      "channel" -> builder.setChannel(CardAction.Channel.newBuilder().setSource(data["source"].asInt()))
      "play_wellspring" -> builder.setPlayWellspring(
        CardAction.PlayWellspring.newBuilder().setPosition(data["position"].asInt()).setCardRulesId(data["card"].asInt())
      )

      "invoke" -> builder.setInvoke(
        CardAction.Invoke.newBuilder()
          .setPosition(data["position"].asInt())
          .setCardRulesId(data["card"].asInt())
          .setTarget(target(data["target"]))
          .setX(data.path("x").asInt())
      )

      "activate" -> builder.setActivate(
        CardAction.Activate.newBuilder()
          .setSource(data["source"].asInt())
          .setAbility(data["ability"].asInt())
          .setTarget(target(data["target"]))
      )

      "form_pack" -> builder.setFormPack(
        CardAction.FormPack.newBuilder().setFront(data["front"].asInt()).setBehind(data["behind"].asInt())
      )

      "attack" -> builder.setAttack(CardAction.Attack.newBuilder().addAllAttackers(data["attackers"].map { it.asInt() }))
      "guard" -> builder.setGuard(CardAction.Guard.newBuilder().addAllGuards(data["guards"].map(::guardOrder)))
      "discard" -> builder.setDiscard(
        CardAction.Discard.newBuilder().setPosition(data["position"].asInt()).setCardRulesId(data["card"].asInt())
      )

      "mill" -> builder.setMill(
        CardAction.Mill.newBuilder().setPosition(data["position"].asInt()).setCardRulesId(data["card"].asInt())
      )

      "arrange" -> builder.setArrange(
        CardAction.Arrange.newBuilder()
          .addAllTop(data["top"].map { it.asInt() })
          .addAllBottom(data.path("bottom").map { it.asInt() })
      )

      else -> throw CardTable.Failure("an unknown action: $action")
    }
    return builder.build()
  }

  /**
   * [view] is the table's view of one seat; [names] are the masters at the table. [refusal] is the table's answer to
   * an action of this seat that it did not take.
   */
  fun view(matchId: Long, view: JsonNode, names: Map<CardSeat, String>, refusal: JsonNode? = null): View {
    val state = view["state"]
    val numbers = view["numbers"]
    return View.newBuilder()
      .setMatchId(matchId)
      .setSeat(seat(view["seat"]))
      .setTurn(state["turn"].asInt())
      .setActive(seat(state["active"]))
      .setPhase(phase(state["phase"]))
      .setAwaiting(awaiting(state["awaiting"]))
      .setFirst(master(state["first"], names.getValue(CardSeat.FIRST)))
      .setSecond(master(state["second"], names.getValue(CardSeat.SECOND)))
      .addAllField(state["field"].properties().map { (id, card) -> fieldCard(id.toInt(), card, numbers[id]) })
      .addAllChain(state["chain"].map(::spell))
      .setBattle(battle(state["battle"]))
      .addAllHand(view["hand"].map { handCard(it["position"], it["card"]) })
      .addAllArrange(view["arrange"].map { it.asInt() })
      .setOptions(options(view["options"]))
      .addAllMoves(view["moves"].map { View.Move.newBuilder().setSeat(seat(it["seat"])).setAction(fromEngine(it["action"])).build() })
      .setClock(clock(view["clock"]))
      .setRefusal(refusal?.let { if (it.isTextual) it.asText() else it.toString() } ?: "")
      .build()
  }

  private fun case(name: String, fill: ObjectNode.() -> Unit): JsonNode {
    val data = nodes.objectNode().apply(fill)
    return nodes.objectNode().set(name, data)
  }

  private fun target(target: CardTarget?): JsonNode {
    return when (target?.targetCase) {
      CardTarget.TargetCase.MASTER -> nodes.objectNode().put("master", engineSeat(target.master))
      CardTarget.TargetCase.BESTIA -> nodes.objectNode().put("bestia", target.bestia)
      CardTarget.TargetCase.FIXTURE -> nodes.objectNode().put("fixture", target.fixture)
      CardTarget.TargetCase.SPELL -> nodes.objectNode().put("spell", target.spell)
      CardTarget.TargetCase.TARGET_NOT_SET, null -> nodes.nullNode()
    }
  }

  private fun target(target: JsonNode?): CardTarget {
    val builder = CardTarget.newBuilder()
    if (target == null || target.isNull) {
      return builder.build()
    }
    val (name, data) = target.properties().single()
    when (name) {
      "master" -> builder.setMaster(seat(data))
      "bestia" -> builder.setBestia(data.asInt())
      "fixture" -> builder.setFixture(data.asInt())
      "spell" -> builder.setSpell(data.asInt())
      else -> throw CardTable.Failure("an unknown target: $target")
    }
    return builder.build()
  }

  private fun guardOrder(order: JsonNode): CardGuardOrder {
    return CardGuardOrder.newBuilder().setGuard(order["guard"].asInt()).setAttacker(order["attacker"].asInt()).build()
  }

  private fun seat(seat: JsonNode): WireSeat {
    return wireSeat(CardSeat.ofEngineName(seat.asText()))
  }

  fun wireSeat(seat: CardSeat): WireSeat {
    return when (seat) {
      CardSeat.FIRST -> WireSeat.CARD_SEAT_FIRST
      CardSeat.SECOND -> WireSeat.CARD_SEAT_SECOND
    }
  }

  private fun engineSeat(seat: WireSeat): String {
    return if (seat == WireSeat.CARD_SEAT_SECOND) CardSeat.SECOND.engineName else CardSeat.FIRST.engineName
  }

  private fun phase(phase: JsonNode): CardPhase {
    return CardPhase.valueOf("CARD_PHASE_" + phase.asText().uppercase())
  }

  private fun awaiting(awaiting: JsonNode): View.Awaiting {
    val (kind, seat) = awaiting.properties().single()
    return View.Awaiting.newBuilder()
      .setKind(View.Awaiting.Kind.valueOf("KIND_" + kind.uppercase()))
      .setSeat(seat(seat))
      .build()
  }

  private fun master(master: JsonNode, name: String): View.Master {
    return View.Master.newBuilder()
      .setName(name)
      .setHealth(master["health"].asInt())
      .addAllMana(
        master["mana"].properties().map { (element, amount) ->
          View.Mana.newBuilder()
            .setElement(CardElement.valueOf("CARD_ELEMENT_" + element.uppercase()))
            .setAmount(amount.asInt())
            .build()
        }
      )
      .setDeckSize(master["deck_size"].asInt())
      .setHandSize(master["hand_size"].asInt())
      .addAllGrave(master["grave"].map { it.asInt() })
      .addAllBanished(master.path("banished").map { it.asInt() })
      .setWellspringPlayed(master["wellspring_played"].asBoolean())
      .build()
  }

  /** [numbers] is attack and health left, for a Bestia only. */
  private fun fieldCard(id: Int, card: JsonNode, numbers: JsonNode?): View.FieldCard {
    return View.FieldCard.newBuilder()
      .setId(id)
      .setCardRulesId(card["card"].asInt())
      .setMaster(seat(card["master"]))
      .setExhausted(card["exhausted"].asBoolean())
      .setDrowsy(card["drowsy"].asBoolean())
      .setAttack(numbers?.get(0)?.asInt() ?: 0)
      .setHealth(numbers?.get(1)?.asInt() ?: 0)
      .setVenomed(card.path("venomed").asBoolean())
      .setRegrows(card.path("regrows").asInt())
      .build()
  }

  private fun spell(spell: JsonNode): View.Spell {
    val builder = View.Spell.newBuilder()
      .setId(spell["id"].asInt())
      .setMaster(seat(spell["master"]))
      .setCardRulesId(spell["card"].asInt())
      .setTarget(target(spell["target"]))
      .setX(spell.path("x").asInt())
    spell["ability"]?.let { builder.setAbility(it.asInt()) }
    spell["source"]?.let { builder.setSource(it.asInt()) }
    return builder.build()
  }

  private fun battle(battle: JsonNode): View.Battle {
    val guards = battle["guards"].properties().flatMap { (attacker, guards) ->
      guards.map { CardGuardOrder.newBuilder().setGuard(it.asInt()).setAttacker(attacker.toInt()).build() }
    }
    val packs = battle.path("packs").properties().map { (front, behind) -> pack(front.toInt(), behind.asInt()) }
    return View.Battle.newBuilder()
      .addAllAttackers(battle["attackers"].map { it.asInt() })
      .addAllGuards(guards)
      .addAllPacks(packs)
      .build()
  }

  private fun pack(front: Int, behind: Int): View.Pack {
    return View.Pack.newBuilder().setFront(front).setBehind(behind).build()
  }

  private fun handCard(position: JsonNode, card: JsonNode): View.HandCard {
    return View.HandCard.newBuilder().setPosition(position.asInt()).setCardRulesId(card.asInt()).build()
  }

  private fun options(options: JsonNode): View.Options {
    val builder = View.Options.newBuilder()
      .addAllWellsprings(options["wellsprings"].map { it.asInt() })
      .addAllChannels(options["channels"].map { it.asInt() })
      .addAllInvokes(options["invokes"].map(::invokeOption))
      .addAllActivations(options["activations"].map(::activateOption))
      .addAllAttackers(options["attackers"].map { it.asInt() })
      .addAllGuards(options["guards"].map(::guardOrder))
      .putAllGuardsNeeded(options["guards_needed"].properties().associate { (attacker, n) -> attacker.toInt() to n.asInt() })
      .addAllPacks(options["packs"].map { pack(it[0].asInt(), it[1].asInt()) })
      .setMulligan(options["mulligan"].asBoolean())
      .setOnlyPass(options["only_pass"].asBoolean())
    options["upkeep"].takeUnless { it.isNull }?.let { upkeep ->
      builder.setUpkeep(
        View.UpkeepOption.newBuilder()
          .setSource(upkeep["source"].asInt())
          .setCardRulesId(upkeep["card"].asInt())
          .setCost(upkeep["cost"].asText())
          .setCanPay(upkeep["can_pay"].asBoolean())
      )
    }
    return builder.build()
  }

  private fun invokeOption(option: JsonNode): View.InvokeOption {
    return View.InvokeOption.newBuilder()
      .setPosition(option["position"].asInt())
      .setCardRulesId(option["card"].asInt())
      .addAllTargets(option["targets"].map(::target))
      .setMaxX(option["max_x"].asInt())
      .build()
  }

  private fun activateOption(option: JsonNode): View.ActivateOption {
    return View.ActivateOption.newBuilder()
      .setSource(option["source"].asInt())
      .setAbility(option["ability"].asInt())
      .setCardRulesId(option["card"].asInt())
      .setText(option["text"].asText())
      .addAllTargets(option["targets"].map(::target))
      .build()
  }

  private fun clock(clock: JsonNode): View.Clock {
    val running = clock["running"].takeUnless { it.isNull }?.let(::seat) ?: WireSeat.CARD_SEAT_UNSPECIFIED
    return View.Clock.newBuilder()
      .setFirstMs(clock["first_ms"].asLong())
      .setSecondMs(clock["second_ms"].asLong())
      .setRunning(running)
      .build()
  }
}
