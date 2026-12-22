package net.bestia.zone.worldboss.persistence

import org.springframework.data.jpa.repository.JpaRepository

interface StoredWorldBossRepository : JpaRepository<StoredWorldBoss, Long>
