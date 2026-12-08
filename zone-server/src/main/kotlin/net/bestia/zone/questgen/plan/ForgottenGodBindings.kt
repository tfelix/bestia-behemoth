package net.bestia.zone.questgen.plan

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.text.TextArg
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component

/**
 * What a forgotten god's quest points at: its fallen shrine, where the stone and the god's good are laid down, and
 * the temples of the three towns nearest it, where the god's good is offered once the shrine stands. The nearest town
 * asks: it posts the request on its board.
 */
@Component
class ForgottenGodBindings(
  private val worldService: WorldService,
  private val landmarks: QuestLandmarks,
  private val config: QuestgenConfig,
) : SeedBindings {

  override val kinds = setOf(QuestSeed.Kind.FORGOTTEN_GOD)

  override fun bindings(slot: BindSlot, seed: QuestSeed): List<Binding> {
    val binding = when (slot) {
      BindSlot.IDOL_STONE -> materialOf(seed, STONE)
      BindSlot.IDOL_GOODS -> materialOf(seed, GOODS)
      BindSlot.NEAREST_GOD_TEMPLE -> offeringAt(seed, 0, ARG_NEAREST_TEMPLE)
      BindSlot.SECOND_GOD_TEMPLE -> offeringAt(seed, 1, ARG_SECOND_TEMPLE)
      BindSlot.THIRD_GOD_TEMPLE -> offeringAt(seed, 2, ARG_THIRD_TEMPLE)
      else -> null
    }

    return listOfNotNull(binding)
  }

  override fun argsOf(seed: QuestSeed): Map<String, TextArg> {
    val town = seed.askingTown ?: return emptyMap()
    val chronicle = chronicle()
    val culture = ChronicleNames.cultureOfSettlement(chronicle, town)
    val god = ChronicleNames.deityOf(chronicle, seed.subject.index, culture) ?: return emptyMap()

    return mapOf(ARG_GOD to TextArg.Name(god)) + landmarks.namedPlace(ARG_TOWN, town)
  }

  private fun materialOf(seed: QuestSeed, index: Int): Binding? {
    val material = seed.materials.getOrNull(index) ?: return null
    val town = seed.askingTown ?: return null
    val at = seed.shrine?.let(::positionOf) ?: return null

    return Binding(target = WorldTarget.settlement(town), at = at, itemId = material.itemId, amount = material.amount)
  }

  /** @param order the town's place by distance from the shrine, nearest first */
  private fun offeringAt(seed: QuestSeed, order: Int, arg: String): Binding? {
    val good = seed.materials.getOrNull(GOODS) ?: return null
    val town = seed.others.getOrNull(FIRST_TOWN + order)?.index ?: return null
    val at = landmarks.townAt(town) ?: return null

    return Binding(WorldTarget.idol(town), at, landmarks.namedPlace(arg, town), itemId = good.itemId, amount = config.godOfferingUnits)
  }

  private fun positionOf(shrine: Actor): Vec2d? {
    return when (shrine.type) {
      ActorType.SETTLEMENT -> landmarks.townAt(shrine.index)
      ActorType.SITE -> chronicle().sites.getOrNull(shrine.index)?.position
      else -> null
    }
  }

  private fun chronicle(): Chronicle {
    return worldService.generated.world.chronicle
  }

  private companion object {
    /** The order of the shrine's materials, as the seed asks for them. */
    const val STONE = 0
    const val GOODS = 1

    /** The seed's others are the shrine and then the towns. */
    const val FIRST_TOWN = 1

    const val ARG_GOD = "god"
    const val ARG_TOWN = "town"
    const val ARG_NEAREST_TEMPLE = "nearest_temple"
    const val ARG_SECOND_TEMPLE = "second_temple"
    const val ARG_THIRD_TEMPLE = "third_temple"
  }
}
