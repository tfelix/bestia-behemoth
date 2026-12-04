package net.bestia.zone.townworks.persistence

import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import net.bestia.zone.townworks.TownWork
import java.io.Serializable

/**
 * How far one town's work is funded. [built] is kept rather than derived from the goal, so a changed goal in the
 * config cannot take a finished work down again.
 *
 * Version stamped like `SettlementTreasury`: settlement indices are re-used by the next world.
 */
@Entity
@Table(name = "town_work")
class TownWorkRecord(
  @EmbeddedId
  var id: Key = Key(),

  @Column(nullable = false)
  var donated: Long = 0,

  @Column(nullable = false)
  var built: Boolean = false,

  @Column(name = "world_shape_version", nullable = false)
  var worldShapeVersion: Long = 0,

  @Column(name = "pipeline_version", nullable = false)
  var pipelineVersion: Long = 0,
) {

  @Embeddable
  data class Key(
    @Column(nullable = false)
    var settlement: Int = 0,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    var work: TownWork = TownWork.POST_OFFICE_UPGRADE,
  ) : Serializable
}
