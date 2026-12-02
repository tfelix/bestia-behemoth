package net.bestia.zone.prop.kit

import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.prop.PlayerStructureService
import org.springframework.stereotype.Component

/** The Enchantment Altar Kit (`items.yml` id 819), made in Handiwork with Magic Artisan. */
@Component
class EnchantmentAltarKitScript(
  structures: PlayerStructureService
) : StructureKitScript(structures, StaticEntityKind.ENCHANTMENT_ALTAR, BUILD_SECONDS) {

  override val itemId = 819L

  private companion object {
    /** A stone slab takes a little longer than the carving table next to it in the tree. */
    const val BUILD_SECONDS = 30f
  }
}
