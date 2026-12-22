package net.bestia.zone.doomsday

import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.config.BootCompletion
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.doomsday.persistence.StoredWorldEnd
import net.bestia.zone.doomsday.persistence.StoredWorldEndRepository
import net.bestia.zone.doomsday.persistence.WorldLegacy
import net.bestia.zone.doomsday.persistence.WorldLegacyRepository
import net.bestia.zone.message.AnnouncementSMSG
import net.bestia.zone.message.AnnouncementSMSG.Announcement
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.session.AccountConnectedEvent
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.persistence.WorldRepository
import net.bestia.zone.world.settlement.SettlementFates
import org.springframework.context.ApplicationEventPublisher
import org.springframework.context.event.EventListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The last day of a world, on every node. The node that directs the world decides: it opens the window, counts
 * it down and ends the world. Every other node reads the window and the end from the database, so its players
 * hear the countdown, see the final sequence and are sent away too.
 *
 * The last day: once its fate is decided, a Last Stand or the Calling runs for a day with a countdown.
 * When it closes, every client plays its final sequence, the end goes on record and the server restarts into a
 * new world.
 */
@Service
class WorldEnd(
  private val config: DoomsdayConfig,
  private val director: DoomsdayDirector,
  private val windows: StoredWorldEndRepository,
  private val legacies: WorldLegacyRepository,
  private val worlds: WorldRepository,
  private val worldService: WorldService,
  private val fates: SettlementFates,
  private val out: OutMessageProcessor,
  private val events: ApplicationEventPublisher,
  private val avatarFall: DoomAvatarFall,
  private val boot: BootCompletion,
  private val clock: Clock = Clock.systemUTC(),
  private val leases: JobLeases = JobLeases.ALL_HELD,
) {

  /** The window as this node last read it; null while none is open. */
  @Volatile
  private var window: StoredWorldEnd? = null

  /** The countdown mark this node announced last, while it does not direct the world. */
  private var warnedHere: Int? = null

  /** The final sequence once it plays, for masters who log in during it. */
  @Volatile
  private var sequence: WorldEndSMSG? = null

  /** Transactional, so the end record commits before anyone is sent away. */
  @Scheduled(fixedDelay = RUN_EVERY_MS, initialDelay = RUN_EVERY_MS)
  @Transactional
  @Synchronized
  fun run() {
    if (!boot.isComplete || hasEnded()) {
      return
    }
    if (!leases.holds(JobLeases.DIRECTING)) {
      follow()
      return
    }
    val open = openWindow() ?: openByFate() ?: return
    if (avatarFall.take() && open.ending == DoomEnding.LOST) {
      beatBack()
      return
    }
    val left = Duration.between(clock.instant(), open.endsAt)

    when {
      left <= Duration.ZERO -> finish(open)
      left.seconds <= config.endSequenceSeconds -> playSequence(open)
      else -> warn(open, left)
    }
  }

  /** Opens a window that ends the world after [lasting], whatever the doom clock says. For a GM. */
  @Transactional
  @Synchronized
  fun open(ending: DoomEnding, lasting: Duration): StoredWorldEnd {
    val opened = windows.save(StoredWorldEnd(ending = ending, endsAt = clock.instant() + lasting))
    LOG.warn { "The world's end is decided: $ending at ${opened.endsAt}" }
    if (!leases.holds(JobLeases.DIRECTING)) {
      // A GM on another node: every node announces the window when it reads it, and the directing node raises the Avatar.
      return opened
    }
    window = opened
    sequence = null
    warn(opened, lasting)
    if (ending == DoomEnding.LOST) {
      director.lastStandOpened()
    }
    return opened
  }

  /**
   * Closes the window without an end, and answers which one it was. A Last Stand counts as won: the world is pushed
   * back from the brink. A Calling opens again on the next run while the world is past its cap.
   */
  @Transactional
  @Synchronized
  fun beatBack(): DoomEnding? {
    val open = storedWindow() ?: return null
    windows.delete(open)
    window = null
    sequence = null

    if (open.ending == DoomEnding.LOST) {
      director.set(config.lastStandPushBackTo)
      out.sendToAllConnected(AnnouncementSMSG(Announcement.LAST_STAND_WON))
    }
    LOG.warn { "The world's end was beaten back: ${open.ending}" }
    return open.ending
  }

  /** The final sequence as it would play now, for a GM to look at. Ends nothing. */
  fun preview(ending: DoomEnding): WorldEndSMSG {
    return summaryOf(ending, config.endSequenceSeconds.toInt())
  }

  /** A master who logs in during the final sequence sees it too. */
  @EventListener
  fun onConnected(event: AccountConnectedEvent) {
    val playing = sequence ?: return
    val open = window ?: return
    out.sendToPlayer(event.accountId, playing.copy(secondsLeft = secondsLeft(open)))
  }

  private fun openByFate(): StoredWorldEnd? {
    if (!config.enabled) {
      return null
    }
    val ending = director.ending() ?: return null
    return open(ending, Duration.ofMinutes((config.endWindowHours * 60).roundToInt().toLong()))
  }

  private fun openWindow(): StoredWorldEnd? {
    val stored = storedWindow()
    // The Avatar is not stored, so a Last Stand this node did not open needs one: after a restart, or opened on another node.
    if (see(stored) && stored?.ending == DoomEnding.LOST) {
      director.lastStandOpened()
    }
    return stored
  }

  /** What a node that does not direct the world does: it shows what the directing node decided. */
  private fun follow() {
    val endedAt = worlds.findFirstByOrderByIdAsc()?.endedAt
    if (endedAt != null) {
      leave(endedAt)
      return
    }
    val open = storedWindow()
    see(open)
    if (open == null) {
      return
    }
    // The Avatar fell on this node's ground.
    if (avatarFall.take() && open.ending == DoomEnding.LOST) {
      beatBack()
      return
    }
    val left = Duration.between(clock.instant(), open.endsAt)
    if (left.seconds <= config.endSequenceSeconds) {
      playSequence(open)
      return
    }
    val minutesLeft = ceil(left.seconds / 60.0).toInt()
    val mark = dueMark(warnedHere, minutesLeft) ?: return
    out.sendToAllConnected(countdownOf(open.ending, minutesLeft))
    warnedHere = mark
  }

  /** The world ended on the directing node. */
  private fun leave(endedAt: Instant) {
    val legacy = legacies.findTopByEndedAtLessThanEqualOrderByEndedAtDesc(endedAt)
    if (legacy == null) {
      LOG.error { "The world ended at $endedAt but its end is not on record; asking again" }
      return
    }
    worldService.record.endedAt = endedAt
    LOG.warn { "The world ${legacy.worldName} has ended on the directing node" }
    events.publishEvent(WorldEndedEvent(legacy))
  }

  private fun storedWindow(): StoredWorldEnd? {
    return windows.findById(StoredWorldEnd.ONLY).orElse(null)
  }

  /**
   * Takes the window as the database has it now.
   *
   * @return whether this node sees the window for the first time
   */
  private fun see(stored: StoredWorldEnd?): Boolean {
    val known = window
    // Seconds: a timestamp comes back from the database shorter than it went in.
    val isSame = stored != null && known != null &&
      stored.ending == known.ending && stored.endsAt.epochSecond == known.endsAt.epochSecond
    if (stored == null && known?.ending == DoomEnding.LOST) {
      // Beaten back on another node, which told only its own players.
      out.sendToAllConnected(AnnouncementSMSG(Announcement.LAST_STAND_WON))
    }
    if (!isSame) {
      sequence = null
      warnedHere = null
    }
    window = stored
    return stored != null && !isSame
  }

  /** Announces the countdown at the first sight of the window, then once at each of [WARNINGS]. */
  private fun warn(open: StoredWorldEnd, left: Duration) {
    val minutesLeft = ceil(left.seconds / 60.0).toInt()
    val mark = dueMark(open.warnedAtMinutes, minutesLeft) ?: return
    out.sendToAllConnected(countdownOf(open.ending, minutesLeft))
    open.warnedAtMinutes = mark
    windows.save(open)
  }

  /** The countdown mark to announce now, or null when [warnedAt] is still the latest one. */
  private fun dueMark(warnedAt: Int?, minutesLeft: Int): Int? {
    if (warnedAt != null && WARNINGS.none { it < warnedAt && minutesLeft <= it }) {
      return null
    }
    return WARNINGS.filter { it >= minutesLeft }.minOrNull() ?: minutesLeft
  }

  private fun countdownOf(ending: DoomEnding, minutesLeft: Int): AnnouncementSMSG {
    val inHours = minutesLeft >= HOURS_FROM_MINUTES
    val kind = when (ending) {
      DoomEnding.LOST -> if (inHours) Announcement.LAST_STAND else Announcement.LAST_STAND_SOON
      DoomEnding.SAVED -> if (inHours) Announcement.CALLING else Announcement.CALLING_SOON
    }
    val amount = if (inHours) (minutesLeft / 60.0).roundToInt() else minutesLeft

    return AnnouncementSMSG(kind, listOf(amount.toString()))
  }

  private fun playSequence(open: StoredWorldEnd) {
    if (sequence != null) {
      return
    }
    val playing = summaryOf(open.ending, secondsLeft(open))
    sequence = playing
    val told = out.sendToAllConnected(playing)
    LOG.warn { "Playing the world's final sequence for $told connection(s)" }
  }

  private fun finish(open: StoredWorldEnd) {
    playSequence(open)
    val summary = summaryOf(open.ending, 0)
    val world = worldService.record
    val now = clock.instant()

    val legacy = legacies.save(
      WorldLegacy(
        worldName = summary.worldName,
        seed = world.seed,
        threat = summary.threat,
        ending = summary.ending,
        daysLived = summary.daysLived,
        tPercent = summary.tPercent,
        townsLost = summary.townsLost,
        bornAt = world.createdAt,
        endedAt = now,
        worldId = world.id,
      )
    )
    world.endedAt = now
    worlds.save(world)
    LOG.warn { "The world ${summary.worldName} has ended: $summary" }

    events.publishEvent(WorldEndedEvent(legacy))
  }

  private fun summaryOf(ending: DoomEnding, secondsLeft: Int): WorldEndSMSG {
    val world = worldService.record
    val status = director.status()

    return WorldEndSMSG(
      ending = ending,
      worldName = world.name,
      threat = status.kind,
      daysLived = Duration.between(world.createdAt, clock.instant()).toDays().toInt(),
      tPercent = status.tPercent.roundToInt(),
      townsLost = fates.fallen().size,
      secondsLeft = secondsLeft,
    )
  }

  private fun secondsLeft(open: StoredWorldEnd): Int {
    return Duration.between(clock.instant(), open.endsAt).seconds.coerceAtLeast(0).toInt()
  }

  /** An ended world waits for the restart that replaces it. */
  private fun hasEnded(): Boolean {
    return worldService.record.endedAt != null
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    const val RUN_EVERY_MS = 10_000L

    /** Countdown marks in minutes. The final sequence takes over after the last one. */
    val WARNINGS = listOf(24 * 60, 60, 10)

    /** Shorter countdowns are told in minutes. */
    const val HOURS_FROM_MINUTES = 120
  }
}
