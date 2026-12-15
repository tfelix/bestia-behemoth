package net.bestia.zone.cards

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.script.ItemScript
import net.bestia.zone.script.ScriptArgs
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * A card album opens its window. The client sends `OpenCardAlbumCMSG` for it, so using it here always refuses and
 * keeps the album; it only exists because every usable item needs a script.
 */
@Component
class CardAlbumScript : ItemScript {

  override val itemId: Long = CardAlbums.ITEM_ID

  override fun execute(world: World, userId: EntityId, args: ScriptArgs): Boolean {
    LOG.debug { "Entity $userId used a card album directly; it opens through OpenCardAlbumCMSG" }
    return false
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
