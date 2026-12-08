package net.bestia.zone.pantheon

import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.core.Domain
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.battle.BestiaKind
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.spawn.ecs.WildSpawnerService
import net.bestia.zone.townsfolk.knowledge.ChronicleNames
import net.bestia.zone.townsfolk.knowledge.PatronGods
import net.bestia.zone.world.SettlementLoreService
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap

/** Every town's god and sacred species, worked out from the chronicle and the dens on first ask. */
@Service
class TownPatrons(
  private val worldService: WorldService,
  private val wildSpawner: WildSpawnerService,
  private val catalogue: BestiaCatalogue,
) {

  private val patrons = ConcurrentHashMap<Int, Holder>()

  private val positions: Map<Int, Vec2d> by lazy {
    SettlementLoreService.settlementPositions(worldService.generated)
  }

  private val dens: List<SacredSpecies.Den> by lazy {
    val metres = worldService.config.voxelSize

    wildSpawner.dens.mapNotNull { den ->
      val species = catalogue.find(den.bestiaId)?.takeUnless { it.boss } ?: return@mapNotNull null
      SacredSpecies.Den(species.id, species.kind, den.position.x * metres, den.position.y * metres)
    }
  }

  /** The god of [settlement], or null for a town that knows none. Works for ruins too. */
  fun of(settlement: Int): TownPatron? {
    return patrons.computeIfAbsent(settlement) { Holder(resolve(it)) }.patron
  }

  /** The god's name as the people of [settlement] say it. */
  fun godNameOf(patron: TownPatron): String? {
    return godNameOf(patron.deity, patron.settlement)
  }

  /** The name of [deity] as the people of [settlement] say it, whether or not they keep that god. */
  fun godNameOf(deity: Int, settlement: Int): String? {
    val culture = ChronicleNames.cultureOfSettlement(chronicle(), settlement)

    return ChronicleNames.deityOf(chronicle(), deity, culture)
  }

  private fun resolve(settlement: Int): TownPatron? {
    val chronicle = chronicle()
    val deity = PatronGods.of(chronicle, settlement)
    val domain = chronicle.deities.getOrNull(deity)?.domain ?: return null

    return TownPatron(settlement, deity, domain, sacredSpeciesOf(settlement, domain))
  }

  private fun sacredSpeciesOf(settlement: Int, domain: Domain): Long? {
    val record = chronicle().settlements.getOrNull(settlement) ?: return null
    if (record.isRuin) return null
    val kind = domain.sacred?.let { BestiaKind.valueOf(it.name) } ?: return null
    val at = positions[settlement] ?: return null

    return SacredSpecies.pick(dens, kind, at.x, at.y, worldService.record.seed, settlement)
  }

  private fun chronicle(): Chronicle {
    return worldService.generated.world.chronicle
  }

  /** [ConcurrentHashMap] holds no null values, and a town without a god is a real answer. */
  private class Holder(val patron: TownPatron?)
}
