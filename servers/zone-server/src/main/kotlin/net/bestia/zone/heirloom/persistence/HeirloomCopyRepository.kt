package net.bestia.zone.heirloom.persistence

import org.springframework.data.jpa.repository.JpaRepository

interface HeirloomCopyRepository : JpaRepository<HeirloomCopy, Long>
