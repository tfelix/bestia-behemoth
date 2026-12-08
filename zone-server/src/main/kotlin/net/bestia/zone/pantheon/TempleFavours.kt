package net.bestia.zone.pantheon

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.pantheon.blessing.PatronBlessing
import net.bestia.zone.pantheon.persistence.TempleFavour
import net.bestia.zone.pantheon.persistence.TempleFavourRepository
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.MasterPresenceChangedEvent
import org.springframework.context.event.EventListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * A god's favour for the masters who filled its temple: the god's blessing at the feast's strength for a real day.
 * A blessing is not saved with the master, so the favour is kept here and given again whenever the master is
 * played. Off the tick.
 */
@Service
class TempleFavours(
  private val repository: TempleFavourRepository,
  private val patrons: TownPatrons,
  private val statusEffects: StatusEffectService,
  private val world: WorldView,
  private val sessions: ConnectionInfoService,
  private val asyncJobs: AsyncJobExecutor,
  private val config: TempleConfig,
  private val clock: Clock = Clock.systemUTC(),
  private val masters: MasterEntityResolver = MasterEntityResolver(sessions),
  private val leases: JobLeases = JobLeases.ALL_HELD,
) {

  /** The god of [settlement] favours each of [masterIds] for a day from now. */
  @Transactional
  fun grant(masterIds: Collection<Long>, settlement: Int) {
    val theme = patrons.of(settlement)?.let { DomainCustoms.of(it.domain).blessing } ?: return
    val until = clock.instant().plus(config.favourLasts)
    masterIds.forEach { masterId ->
      val favour = repository.findByMasterIdAndTheme(masterId, theme) ?: TempleFavour(masterId = masterId, theme = theme)
      favour.lastsUntil = until
      repository.save(favour)
    }

    afterCommit { masterIds.forEach { bestow(it, theme, until) } }
  }

  @EventListener
  fun onPresenceChanged(event: MasterPresenceChangedEvent) {
    if (!event.online) return

    asyncJobs.submit(KEY_PREFIX + event.masterId) {
      repository.findAllByMasterIdAndLastsUntilAfter(event.masterId, clock.instant())
        .forEach { bestow(event.masterId, it.theme, it.lastsUntil) }
    }
  }

  @Scheduled(fixedDelay = FORGET_EVERY_MS, initialDelay = FORGET_EVERY_MS)
  @Transactional
  fun forgetExpired() {
    if (!leases.holds(JobLeases.HOUSEKEEPING)) return

    repository.deleteAllByLastsUntilBefore(clock.instant())
  }

  /** On the master who is played now; one who is not gets it when they are played again. */
  private fun bestow(masterId: Long, theme: BlessingTheme, until: Instant) {
    val accountId = sessions.activeMasters().entries.firstOrNull { it.value == masterId }?.key ?: return
    val masterEntityId = masters.selectedMasterEntityOf(accountId) ?: return
    val seconds = Duration.between(clock.instant(), until).seconds.toDouble()
    if (seconds <= 0) return

    world.post {
      statusEffects.applyEffect(
        this, masterEntityId, theme.effect, PatronBlessing.FAVOUR_LEVEL,
        durationSeconds = seconds, potency = PatronBlessing.FAVOUR_POTENCY,
      )
      LOG.debug { "Master $masterId stands in the favour of a $theme god for ${seconds.toLong()} s" }
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    const val KEY_PREFIX = "temple-favour:"
    const val FORGET_EVERY_MS = 60 * 60 * 1000L
  }
}
