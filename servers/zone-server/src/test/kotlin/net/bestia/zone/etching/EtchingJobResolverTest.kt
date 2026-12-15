package net.bestia.zone.etching

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.persistence.AsyncJobExecutor
import kotlin.test.Test

class EtchingJobResolverTest {

  private val etchings = mockk<EtchingJobs>(relaxed = true) { every { due() } returns listOf(BESTIA to OWNER) }
  private val jobs = mockk<AsyncJobExecutor> {
    every { submit(any<Long>(), any()) } answers { secondArg<() -> Unit>().invoke() }
  }

  @Test
  fun `a due etching is rolled on its owner's job key`() {
    EtchingJobResolver(etchings, jobs).resolveDue()

    verify { jobs.submit(OWNER, any()) }
    verify { etchings.resolve(BESTIA) }
  }

  @Test
  fun `a node that does not hold the lease rolls nothing`() {
    EtchingJobResolver(etchings, jobs, leases = { false }).resolveDue()

    verify(exactly = 0) { etchings.due() }
  }

  private companion object {
    const val BESTIA = 11L
    const val OWNER = 3L
  }
}
