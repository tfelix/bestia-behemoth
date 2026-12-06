package net.bestia.zone.prop

import java.time.Clock
import net.bestia.worldgen.core.ChunkPos
import org.springframework.stereotype.Component
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.structure.StructurePieceCatalogue

/**
 * The crafting stations players have put up.
 *
 * The second [WorldObjectSource], and the case the interface was written for: `StaticEntityKind`'s own class
 * note has said since it was written that the enum is "deliberately wider than worldgen's `PropKind`" because
 * it would also have to carry what players build. This is that.
 *
 * Nothing here consults the generator, so it answers on a world that has not finished generating. The lookup is
 * one `HashMap` hit per column - see [PlayerStructureRegistry], which exists precisely so this can be asked
 * from the tick thread.
 */
@Component
class PlayerStructureSource(
  private val structures: PlayerStructureRegistry,
  private val propKinds: PropKindRegistry,
  /** Building pieces reach clients as chunk data through `PieceStream`, never as entities. */
  private val pieces: StructurePieceCatalogue? = null,
  private val clock: Clock = Clock.systemUTC(),
) : WorldObjectSource {

  /**
   * Listed rather than derived, unlike [GeneratedPropSource]'s set, because there is nothing to derive it from:
   * no enumeration of generator flags produces "the kinds a player may build", and these are exactly the
   * stations a kit can put up.
   */
  override val kinds: Set<StaticEntityKind> = setOf(
    StaticEntityKind.WORKBENCH,
    StaticEntityKind.FURNACE,
    StaticEntityKind.FORGE,
    StaticEntityKind.TANNING_RACK,
    StaticEntityKind.LOOM,
    StaticEntityKind.GLASS_FURNACE,
    StaticEntityKind.GLASSBLOWING_BENCH,
    StaticEntityKind.ALCHEMY_LABORATORY,
    StaticEntityKind.GEM_CUT_STATION,
    StaticEntityKind.TRANSMUTATION_WORKBENCH,
    StaticEntityKind.CARVING_TABLE,
    StaticEntityKind.MINT,
    StaticEntityKind.CAMPFIRE,
    StaticEntityKind.CHEST,
    StaticEntityKind.BREEDING_FARM,
    StaticEntityKind.INCUBATOR,
    StaticEntityKind.MINING_SHAFT,
    StaticEntityKind.OBSERVATION_OUTPOST,
    StaticEntityKind.MANA_HARVESTER,
    StaticEntityKind.ENCHANTMENT_ALTAR,
  )

  /** A station near a bestia has to be there for a roaming NPC to attack, with or without its master online. */
  override val scope = WorldObjectScope.SIMULATED

  /**
   * Only what is actually standing. A structure still being built is an ordinary entity instead - see
   * [net.bestia.zone.prop.ecs.construction.ConstructionSite] - and emitting it here as well would leave a finished
   * workbench inside its own scaffolding.
   */
  override fun sitesIn(chunk: ChunkPos): List<WorldObjectSite> =
    structures.`in`(chunk.x, chunk.y)
      .filterNot { it.isUnderConstruction || it.kind in STANDS_AS_ENTITY || pieces?.isPiece(it.kind) == true }
      .map { siteOf(it) }

  /**
   * One structure row as a site.
   *
   * `propId` is 0 and `structureId` names the row instead, which is what keeps a station out of
   * [WorldObjectDivergenceRegistry] entirely: a divergence row records a deviation from what the generator
   * would produce, and nothing generated this. Knocking a station down deletes its row instead - see
   * [PlayerStructureDeathSystem].
   *
   * Public because a fresh placement needs the same site to hand to
   * [WorldObjectResidencyService.placeNow], and building it twice is how the two would drift.
   */
  fun siteOf(entry: StructureEntry): WorldObjectSite {
    val spec = propKinds.of(entry.kind)

    return WorldObjectSite(
      kind = entry.kind,
      propId = 0,
      position = entry.position,
      // A station has one model, so there is nothing to roll between - except a campfire, which is lit or cold.
      variant = Campfire.variantAt(entry, clock.instant()),
      // From the collider rather than from a drawn height: a generator measures what it drew, and nothing drew
      // this. The collider is the only statement anywhere of how tall a forge is.
      heightDm = (spec.collider.height * 10).toInt(),
      yaw = entry.yaw,
      structureId = entry.id,
      ownerAccountId = entry.ownerAccountId,
      ownerMasterId = entry.ownerMasterId
    )
  }

  private companion object {
    /** Kinds whose finished row is drawn as an entity of its own, so they can carry state a static prop cannot. */
    val STANDS_AS_ENTITY = setOf(StaticEntityKind.BLACKBOARD)
  }
}
