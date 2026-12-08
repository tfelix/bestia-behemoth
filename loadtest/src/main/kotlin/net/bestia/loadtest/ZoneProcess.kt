package net.bestia.loadtest

import java.nio.file.Files
import java.nio.file.Path

/** The zone's JVM, when it runs on this machine and its pid is known. */
class ZoneProcess(private val pid: Long) {

  /** A full collection, so the heap read after it is live data and not garbage waiting. */
  fun collectGarbage() {
    val jcmd = ProcessBuilder("jcmd", pid.toString(), "GC.run").redirectErrorStream(true).start()
    jcmd.inputStream.readAllBytes()
    check(jcmd.waitFor() == 0) { "jcmd GC.run failed for pid $pid" }
  }

  fun residentBytes(): Long {
    val line = Files.readAllLines(Path.of("/proc/$pid/status")).first { it.startsWith("VmRSS:") }
    return line.split(Regex("\\s+"))[1].toLong() * 1024
  }
}
