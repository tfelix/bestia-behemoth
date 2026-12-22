package net.bestia.zone.chat.net

import net.bestia.account.Authority
import net.bestia.zone.chat.ChatCommand
import net.bestia.zone.chat.ChatSMSG
import net.bestia.zone.chat.ChatType
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.wanderer.Companies
import net.bestia.zone.wanderer.CompanyState
import net.bestia.zone.navigation.route.GroundRoute
import net.bestia.zone.wanderer.WandererCatalogue
import net.bestia.zone.wanderer.WandererConfig
import net.bestia.zone.wanderer.WandererDirections
import net.bestia.zone.wanderer.WandererDirections.SetDate
import net.bestia.zone.wanderer.WandererPlanner.Destination
import net.bestia.zone.wanderer.WandererTowns
import net.bestia.zone.wanderer.WanderingCompany
import net.bestia.zone.wanderer.persistence.StoredCompany.Phase
import net.bestia.zone.world.time.BestiaClock
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.stereotype.Component
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Shows a game master the wandering companies and passes on what it tells them. */
@Component
class WandererChatCommand(
  private val connectionInfoService: ConnectionInfoService,
  private val catalogue: WandererCatalogue,
  private val companies: Companies,
  private val directions: WandererDirections,
  private val towns: WandererTowns,
  private val config: WandererConfig,
  private val clock: BestiaClock,
  private val world: WorldView,
  private val out: OutMessageProcessor,
) : ChatCommand() {

  override val requiredAuthority: Authority = Authority.WANDERERS

  override fun getHelpText(): String {
    return "/wanderer - Where every wandering company is, what it does and its dates. /wanderer call <ID> - It walks " +
      "to you. /wanderer place <ID> - It stands here at once. /wanderer send <ID> <TOWN> - It walks to a town. " +
      "/wanderer pause|resume|away <ID> - It stops, goes on, or leaves the world until you place it again. " +
      "/wanderer date <ID> <YYYY-MM-DD> <HH:MM> [TOWN] - It is in that town, else the nearest to you, at that " +
      "real time (${config.timeZone}). /wanderer cancel <ID> <DATE> - Takes a date back. Companies: " +
      catalogue.companies().joinToString(", ") { it.id }
  }

  override fun isMatch(cmdText: String): Boolean {
    return CMD_REGEX.matches(cmdText.trim())
  }

  override fun execute(playerId: Long, cmdText: String): Boolean {
    val match = CMD_REGEX.find(cmdText.trim()) ?: return false
    val (verb, id, argument) = match.destructured

    if (verb.isEmpty()) {
      catalogue.companies().forEach { reply(playerId, describe(it)) }
      return true
    }

    val company = catalogue.company(id)
    if (company == null) {
      reply(playerId, "There is no company '$id'. Known: ${catalogue.companies().joinToString(", ") { it.id }}.")
      return true
    }

    val answer = try {
      obey(playerId, verb, company, argument.trim()) ?: return false
    } catch (_: OptimisticLockingFailureException) {
      "$id was just being planned. Try again."
    }
    reply(playerId, answer)

    return true
  }

  /** @return what came of it, or null when the command is not complete */
  private fun obey(playerId: Long, verb: String, company: WanderingCompany, argument: String): String? {
    return when (verb) {
      "pause" -> if (directions.pause(company)) "${company.id} stops." else "${company.id} is not on its way or stands already."
      "resume" -> if (directions.resume(company)) "${company.id} goes on." else "${company.id} was not paused."
      "away" -> if (directions.sendAway(company)) "${company.id} left the world." else "${company.id} is not in the world."
      "call" -> send(company, hereOf(playerId) ?: return null)
      "place" -> {
        val isPlaced = directions.place(company, hereOf(playerId) ?: return null)
        if (isPlaced) "${company.id} is here." else "${company.id} broke up or was never in the world."
      }
      "send" -> {
        val town = towns.named(argument) ?: return "No town is called '$argument'."
        send(company, Destination(town.at, town.index))
      }
      "date" -> setDate(playerId, company, argument)
      "cancel" -> {
        val dateId = argument.toLongOrNull() ?: return null
        if (directions.cancel(company, dateId)) "Date #$dateId is cancelled." else "${company.id} has no date #$dateId."
      }
      else -> null
    }
  }

  private fun send(company: WanderingCompany, destination: Destination): String {
    if (!directions.send(company, destination)) return "${company.id} cannot walk there."
    return describe(company)
  }

  private fun setDate(playerId: Long, company: WanderingCompany, argument: String): String? {
    val parts = DATE_REGEX.matchEntire(argument) ?: return null
    val (day, time, townName) = parts.destructured
    val at = try {
      ZonedDateTime.of(LocalDate.parse(day), LocalTime.parse(time), config.timeZone)
    } catch (_: DateTimeException) {
      return "'$day $time' is no date."
    }
    val town = if (townName.isBlank()) {
      towns.nearest((hereOf(playerId) ?: return null).at)
    } else {
      towns.named(townName)
    } ?: return "No town is called '$townName'."

    return when (val outcome = directions.setDate(company, town, at.toInstant())) {
      is SetDate.Kept -> {
        val warning = if (clock.isShifted) " The calendar was moved with /date, so it is off after a restart." else ""
        "Date #${outcome.date.id}: ${company.id} in ${towns.nameOf(town.index)} on ${TIME.format(at)}.$warning"
      }
      SetDate.Passed -> "${TIME.format(at)} has passed."
      is SetDate.TooFar -> "Too far to walk: ${company.id} would be at least ${outcome.late.toMinutes() + 1} minutes late. Place it nearer first."
    }
  }

  private fun describe(company: WanderingCompany): String {
    val state = companies.stateOf(company.id) ?: return "${company.id}: not in the world yet."
    val at = state.positionAt(clock.now().absoluteSecond)
    val place = state.settlement?.let(towns::nameOf) ?: "the country"
    val until = realTime(state.untilSecond)
    val doing = when (state.phase) {
      Phase.STAYING -> "in $place until $until: ${state.stop.activities.joinToString(", ") { it.name.lowercase() }}"
      Phase.TRAVELLING -> "on the way to $place, there $until"
      Phase.AWAY -> "sent away"
      Phase.BROKEN_UP -> "broke up when ${state.lostMember} was killed"
    }
    val paused = if (state.pausedAtSecond != null) " PAUSED." else ""

    return "${company.id}: $doing. At (${at.x}, ${at.y}).$paused${describeDates(company, state)}"
  }

  private fun describeDates(company: WanderingCompany, state: CompanyState): String {
    return directions.datesOf(company).joinToString("") {
      val running = if (it.id == state.dateId) ", being kept" else ""
      " Date #${it.id}: ${towns.nameOf(it.settlement)}, ${realTime(it.startsAtSecond)}$running."
    }
  }

  private fun realTime(second: Long): String {
    return TIME.format(directions.realTimeOf(second).atZone(config.timeZone))
  }

  private fun hereOf(playerId: Long): Destination? {
    val at = world.read {
      get(connectionInfoService.getActiveEntityId(playerId), Position::class)?.toVec3L()
    } ?: return null
    val point = GroundRoute.Point(at.x, at.y)

    return Destination(point, towns.covering(point)?.index)
  }

  private fun reply(playerId: Long, text: String) {
    out.sendToPlayer(playerId, ChatSMSG(text = text, type = ChatType.COMMAND))
  }

  private companion object {
    val CMD_REGEX = Regex("""^/wanderer(?:\s+(call|place|send|pause|resume|away|date|cancel)\s+(\S+)(\s+.+)?)?$""")
    val DATE_REGEX = Regex("""(\d{4}-\d{2}-\d{2})\s+(\d{1,2}:\d{2})(?:\s+(.+))?""")
    val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
  }
}
