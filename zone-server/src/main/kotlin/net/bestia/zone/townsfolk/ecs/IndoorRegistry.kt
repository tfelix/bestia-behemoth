package net.bestia.zone.townsfolk.ecs

import net.bestia.zone.ai.core.state.HourWindow
import net.bestia.zone.geometry.Vec3L
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap

/**
 * Who is indoors, in which bed, and until when.
 *
 * A townsperson who goes to bed with no player about stops existing and is remembered here instead - which
 * costs a map entry rather than an entity, an agent, a plan and a place in every AI wave. With a player near
 * they sleep in the bed, drawn; see `EnterHomeActionTemplate`.
 *
 * Not persisted. Everything in here is derivable from the settlement's seed and the clock, and a row per
 * sleeping villager is the thing this whole layer exists not to have.
 */
@Service
class IndoorRegistry {

  /**
   * @param bed where they lie, in position units
   * @param until the hours they stay in for - a rest window, or a shift. They emerge when the clock leaves it.
   * @param offsetMinutes how far this person's own day sits off the stated hours, so a street does not
   *   refill in a single step. Carried here because the sweep has a record and no person to ask.
   */
  class Indoors(
    val identity: Long,
    val bed: Vec3L,
    val until: HourWindow,
    val offsetMinutes: Int,
  )

  // Concurrent because chat commands and tooling read it off the tick thread while systems write it.
  private val byIdentity = ConcurrentHashMap<Long, Indoors>()

  val size: Int get() = byIdentity.size

  fun enter(identity: Long, bed: Vec3L, until: HourWindow, offsetMinutes: Int) {
    byIdentity[identity] = Indoors(identity, bed, until, offsetMinutes)
  }

  fun isIndoors(identity: Long): Boolean {
    return byIdentity.containsKey(identity)
  }

  /**
   * Everybody whose reason to be inside has passed.
   *
   * Against the clock rather than a countdown, for [net.bestia.zone.ai.bt.UntilHour]'s reason: nothing
   * about an indoor record is ticked, so a duration would have to be counted by somebody, and the somebody
   * would have to still be running while the town is empty.
   */
  fun dueOut(minuteOfDay: Int): List<Indoors> {
    return byIdentity.values.filterNot { it.until.coversMinute(minuteOfDay, it.offsetMinutes) }
  }

  fun leave(identity: Long): Indoors? {
    return byIdentity.remove(identity)
  }

  /** Forgets a whole settlement's indoor people, for when the town is torn down behind a departing player. */
  fun forgetSettlement(settlement: Int) {
    byIdentity.keys.removeIf { TownsfolkIdentity.settlementOf(it) == settlement }
  }
}
