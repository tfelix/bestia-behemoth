package net.bestia.loadtest

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class FleetCounters {
  val playing = AtomicInteger()
  val failed = AtomicInteger()
  val bytesReceived = AtomicLong()
  val messagesReceived = AtomicLong()
}
