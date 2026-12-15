package net.bestia.zone.faction.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.Table

/** The temple a member bound itself to at its priest, by the structure row of the temple's site. */
@Entity
@Table(name = "faction_temple_binding", indexes = [Index(columnList = "site_structure_id")])
class TempleBindingRecord(
  @Id
  @Column(name = "master_id")
  val masterId: Long,

  @Column(name = "site_structure_id", nullable = false)
  val siteStructureId: Long,
)
