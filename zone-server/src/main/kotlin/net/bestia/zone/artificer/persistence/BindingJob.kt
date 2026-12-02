package net.bestia.zone.artificer.persistence

import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToOne
import jakarta.persistence.Table
import net.bestia.zone.item.persistence.ItemContainer
import java.time.Instant

/**
 * An Altar binding under way: the item lies in [container] on the Enchantment Altar until [endsAt], also with its
 * Magic Artisan away or offline, so everything the roll needs is taken when it starts.
 */
@Entity
@Table(name = "binding_job")
class BindingJob(
  @Column(name = "structure_id", nullable = false)
  var structureId: Long = 0,

  @Column(name = "artisan_master_id", nullable = false)
  var artisanMasterId: Long = 0,

  @Column(name = "artisan_name", nullable = false)
  var artisanName: String = "",

  @Column(name = "recipe_id", nullable = false)
  var recipeId: Long = 0,

  /** The item instance on the Altar, by its row id. */
  @Column(name = "item_unique_id", nullable = false)
  var itemUniqueId: Long = 0,

  @Column(name = "chance", nullable = false)
  var chance: Float = 0f,

  /** The chance a failure destroys the item, fixed by Magic Artisan's rank when it starts. */
  @Column(name = "destroy_chance", nullable = false)
  var destroyChance: Float = 0f,

  @Column(name = "ends_at", nullable = false)
  var endsAt: Instant = Instant.EPOCH,

  @OneToOne(cascade = [CascadeType.ALL], orphanRemoval = true)
  @JoinColumn(name = "container_id", nullable = false)
  val container: ItemContainer = ItemContainer(ItemContainer.Type.STORAGE),
) {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  val id: Long = 0
}
