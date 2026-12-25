package net.bestia.zone.mocks

import io.mockk.clearAllMocks
import io.mockk.impl.WeakRef
import io.mockk.impl.stub.Stub
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.extension.AfterAllCallback
import org.junit.jupiter.api.extension.ExtensionContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Clears the mocks a test class made once the class is done, so the test instance and what its stubs captured
 * can be collected. MockK keeps every mock reachable until it is cleared; one stub answering with
 * `world.createEntity` held a whole ECS world for the rest of the run.
 *
 * It also takes the cleared mocks out of MockK's list of all mocks. MockK leaves that to the garbage collector, which
 * rarely gets to it: the list grew to 180,000 entries, and each class walked all of them to clear its own. So a mock
 * must not outlive its class: MockK no longer knows it afterwards and refuses to stub or verify it.
 *
 * Only this thread's mocks: a class runs on one thread, and other classes may still be running beside it.
 */
class ClearMocksExtension : AfterAllCallback {

  override fun afterAll(context: ExtensionContext) {
    // A nested class shares its thread with the enclosing class, whose mocks are still in use.
    if (context.requiredTestClass.isAnnotationPresent(Nested::class.java)) {
      return
    }

    clearAllMocks(currentThreadOnly = true)
    forgetMocksOfThisThread()
  }

  private fun forgetMocksOfThisThread() {
    val gateway = MockKInternals.gatewayOrNull() ?: return
    val stubByMock = MockKInternals.fieldOf(gateway, "stubRepo", "stubs", "map") as ConcurrentHashMap<*, *>
    val threadId = Thread.currentThread().threadId()

    stubByMock.values.removeIf { stub -> ((stub as WeakRef).value as Stub?)?.threadId == threadId }
  }
}
