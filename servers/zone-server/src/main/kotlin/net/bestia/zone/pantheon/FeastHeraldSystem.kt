package net.bestia.zone.pantheon

import net.bestia.zone.chat.ChatSMSG
import net.bestia.zone.chat.ChatType
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.TownCovering
import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Component

/** Tells a master in a feasting town what the town keeps this week: once per feast, on arrival or when it begins. */
@Component
class FeastHeraldSystem(
  private val towns: TownCovering,
  private val calendar: FeastCalendar,
  private val patrons: TownPatrons,
  private val clock: BestiaClock,
  private val worldService: WorldService,
  private val out: OutMessageProcessor,
) : System {
  override val phase = Phase.UPKEEP
  override val schedule: Schedule = Schedule.EverySeconds(5f)

  override val reads: ComponentClassSet = setOf(Master::class, Account::class, Position::class)
  override val writes: ComponentClassSet = setOf(FeastHeard::class)

  override fun update(world: World, deltaTime: Float) {
    val today = clock.now().absoluteDay.toLong()
    val masters = ArrayList<EntityId>()
    world.query(Master::class, Account::class, Position::class).each { masters.add(it) }

    for (master in masters) {
      val at = world.get(master, Position::class)?.toVec3L() ?: continue
      val settlement = towns.settlementAt(at) ?: continue
      val feast = calendar.feastOn(settlement, today) ?: continue
      val heard = FeastHeard(settlement, feast.startDay)
      if (world.get(master, FeastHeard::class) == heard) continue

      world.add(master, heard)
      val account = world.get(master, Account::class)?.accountId ?: continue
      lineFor(feast)?.let { out.sendToPlayer(account, ChatSMSG(type = ChatType.BROADCAST, text = it)) }
    }
  }

  private fun lineFor(feast: Feast): String? {
    val town = ChronicleNames.placeOf(worldService.generated.world.chronicle, feast.settlement) ?: return null

    return when {
      feast.kind == FeastKind.PATRON -> patrons.of(feast.settlement)?.let(patrons::godNameOf)
        ?.let { "$town keeps the feast of $it this week." }
      feast.mourning -> "$town mourns this week, remembering the year ${feast.event?.year}."
      else -> "$town keeps its own week, remembering the year ${feast.event?.year}."
    }
  }
}
