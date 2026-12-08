package net.bestia.zone.questgen.plan

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.entity.observe.WorldTarget
import net.bestia.zone.questgen.seed.QuestSeed
import net.bestia.zone.text.TextArg
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component

/**
 * What a forgotten god's quest points at: its fallen shrine, where the stone and the god's good are laid down. The
 * town that asks posts the request on its board, so every step names that town.
 */
@Component
class ForgottenGodBindings(
  private val worldService: WorldService,
  private val landmarks: QuestLandmarks,
) : SeedBindings {

  override val kinds = setOf(QuestSeed.Kind.FORGOTTEN_GOD)

  override fun bindings(slot: BindSlot, seed: QuestSeed): List<Binding> {
    val binding = when (slot) {
      BindSlot.IDOL_STONE -> materialOf(seed, STONE)
      BindSlot.IDOL_GOODS -> materialOf(seed, GOODS)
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

    const val ARG_GOD = "god"
    const val ARG_TOWN = "town"
  }
}
