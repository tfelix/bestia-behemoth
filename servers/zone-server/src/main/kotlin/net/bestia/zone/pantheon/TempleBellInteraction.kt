package net.bestia.zone.pantheon

import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.pantheon.blessing.PatronBlessing
import net.bestia.zone.prop.PropInteraction
import net.bestia.zone.text.ReadableSMSG
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.settlement.TownCovering
import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Component

/**
 * A temple bell rings for anyone. In the week a town mourns a disaster, ringing it for the dead keeps the custom:
 * once per master and mourning, the god's everyday blessing and the town's regard.
 */
@Component
class TempleBellInteraction(
  private val towns: TownCovering,
  private val calendar: FeastCalendar,
  private val patrons: TownPatrons,
  private val texts: PatronTexts,
  private val clock: BestiaClock,
  private val statusEffects: StatusEffectService,
  private val honor: HonorService,
  private val masters: MasterEntityResolver,
  private val out: OutMessageProcessor,
) : PropInteraction {

  override val kind = StaticEntityKind.TEMPLE_BELL
  override val checksReachItself = true

  /** Master id, settlement and the mourning week's first day. */
  private val rung = HashSet<Triple<Long, Int, Long>>()

  override fun interact(world: World, actorId: EntityId, propId: EntityId): OpError? {
    val pose = world.get(propId, PropPose::class) ?: return null
    val actorAt = world.get(actorId, Position::class)?.toVec3L()
    if (actorAt != null && actorAt.distance(pose.position) > REACH) return null
    val account = world.get(actorId, Account::class)?.accountId ?: return null
    val settlement = towns.settlementAt(pose.position) ?: return null
    val patron = patrons.of(settlement) ?: return null

    val text = ring(world, actorId, settlement, texts.slotsOf(patron))
    out.sendToPlayer(account, ReadableSMSG(propId, text))

    return null
  }

  private fun ring(world: World, actorId: EntityId, settlement: Int, slots: Map<String, TextArg>): TextRef {
    val today = clock.now().absoluteDay.toLong()
    val feast = calendar.feastOn(settlement, today)
    if (feast == null || !feast.mourning) return TextRef(PLAIN_KEY, slots)

    val year = mapOf(SLOT_YEAR to TextArg.Number(feast.event?.year?.toLong() ?: 0L))
    val master = masters.masterEntityOf(world, actorId) ?: return TextRef(PLAIN_KEY, slots)
    val masterId = world.get(master, Master::class)?.masterId ?: return TextRef(PLAIN_KEY, slots)
    rung.removeIf { it.third < feast.startDay }
    if (!rung.add(Triple(masterId, settlement, feast.startDay))) return TextRef(RUNG_KEY, slots + year)

    patrons.of(settlement)?.let {
      statusEffects.applyEffect(world, master, DomainCustoms.of(it.domain).blessing.effect, PatronBlessing.EVERYDAY_LEVEL)
    }
    honor.recordWith(world, HonorAct.KEEP_CUSTOM, master, settlement)

    return TextRef(MOURNING_KEY, slots + year)
  }

  private companion object {
    /** As far as a signpost can be read from; the client walks into reach before it clicks. */
    const val REACH = 8L

    const val PLAIN_KEY = "READABLE_TEMPLE_BELL"
    const val MOURNING_KEY = "READABLE_TEMPLE_BELL_MOURNING"
    const val RUNG_KEY = "READABLE_TEMPLE_BELL_RUNG"

    const val SLOT_YEAR = "year"
  }
}
