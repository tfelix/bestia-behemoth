package net.bestia.zone.questgen.heir

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.guild.GuildInfoReader
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.GuildMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.prop.PropInteraction
import net.bestia.zone.text.ReadableSMSG
import net.bestia.zone.text.TextArg
import net.bestia.zone.text.TextRef
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component

/**
 * A master of the heir guild opens the house's chest once and takes a piece of gear. Everybody else finds it shut,
 * and learns whose it is.
 */
@Component
class HeirChestInteraction(
  private val tombs: HouseTombs,
  private val openings: HeirChestOpenings,
  private val guildInfo: GuildInfoReader,
  private val masters: MasterEntityResolver,
  private val worldService: WorldService,
  private val worldView: WorldView,
  private val jobs: AsyncJobExecutor,
  private val out: OutMessageProcessor,
) : PropInteraction {

  override val kind = StaticEntityKind.HEIR_CHEST

  override fun interact(world: World, actorId: EntityId, propId: EntityId): OpError? {
    val tomb = world.get(propId, PropPose::class)?.position?.let(tombs::atChest) ?: return null
    val account = world.get(actorId, Account::class)?.accountId ?: return null
    val master = masters.masterEntityOf(world, actorId) ?: return null
    val masterId = world.get(master, Master::class)?.masterId ?: return null
    val isHeir = world.get(master, GuildMembership::class)?.houseDynasty == tomb.dynasty
    val house = mapOf(SLOT_HOUSE to houseNameOf(tomb))

    jobs.submit(masterId) {
      val text = if (isHeir) open(tomb, masterId, master, house) else shut(tomb, house)
      out.sendToPlayer(account, ReadableSMSG(propId, text))
    }

    return null
  }

  private fun open(tomb: HouseTombs.Tomb, masterId: Long, master: EntityId, house: Map<String, TextArg>): TextRef {
    val gift = openings.open(tomb, masterId) ?: return TextRef(TAKEN_KEY, house)
    worldView.modify(master) { id ->
      // Added to whatever the master is already due this tick, because a second intent would replace the first.
      val due = get(id, CreateItemsIntent::class)?.grants.orEmpty()
      add(id, CreateItemsIntent(due + gift))
    }

    return TextRef(OPENED_KEY, house)
  }

  private fun shut(tomb: HouseTombs.Tomb, house: Map<String, TextArg>): TextRef {
    val heir = guildInfo.heirOf(tomb.dynasty) ?: return TextRef(SEALED_KEY, house)

    return TextRef(CLAIMED_KEY, house + (SLOT_GUILD to TextArg.Name(heir)))
  }

  private fun houseNameOf(tomb: HouseTombs.Tomb): TextArg {
    return TextArg.Name(ChronicleNames.houseOf(worldService.generated.world.chronicle, tomb.dynasty).orEmpty())
  }

  private companion object {
    const val SEALED_KEY = "READABLE_HEIR_CHEST"
    const val CLAIMED_KEY = "READABLE_HEIR_CHEST_CLAIMED"
    const val OPENED_KEY = "READABLE_HEIR_CHEST_OPENED"
    const val TAKEN_KEY = "READABLE_HEIR_CHEST_TAKEN"
    const val SLOT_HOUSE = "house"
    const val SLOT_GUILD = "guild"
  }
}
