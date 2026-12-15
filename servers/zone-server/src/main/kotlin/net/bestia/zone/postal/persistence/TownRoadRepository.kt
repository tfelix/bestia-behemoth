package net.bestia.zone.postal.persistence

import org.springframework.data.jpa.repository.JpaRepository

interface TownRoadRepository : JpaRepository<TownRoad, Long> {

  fun findByFromSettlementAndToSettlement(fromSettlement: Int, toSettlement: Int): TownRoad?
}
