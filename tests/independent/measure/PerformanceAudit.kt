package io.github.hamzax82ik.pocketmic.core
import org.junit.Test
import org.junit.Assert.assertTrue
import java.lang.management.ManagementFactory
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.sin
class PerformanceAudit {
    @Test fun measure(){
        val os=ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean
        val threads=ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        fun sample(label:String){
            val rt=Runtime.getRuntime()
            println("$label usedHeapMiB="+(rt.totalMemory()-rt.freeMemory())/1048576+" threads="+threads.threadCount+" cpuMs="+os.processCpuTime/1000000+" allocMiB="+threads.totalThreadAllocatedBytes/1048576)
        }
        val id=TestIdentity()
        val states=CopyOnWriteArrayList<SessionState>()
        FakeReceiver(id.context) { FakeReceiver.ready(it) }.use { r ->
            val s=MicSession(SessionConfig(id.fingerprint,"dummy","dummy",AuthInfo("credential","dummy"),48000),
                TcpConnector(listOf("127.0.0.1"),r.port), { states+=it })
            sample("idle");Thread.sleep(2000);sample("idle+2")
            val start=System.nanoTime()
            s.start()
            try {
                repeat(500){ if(states.lastOrNull() !is SessionState.Live) Thread.sleep(10) }
                assertTrue(states.last() is SessionState.Live)
                println("startMs="+(System.nanoTime()-start)/1000000)
                val clock=System.nanoTime()
                val signal=ShortArray(480){(sin(it*2*Math.PI/48)*26000).toInt().toShort()}
                repeat(3000){ i ->
                    val frame=signal.copyOf()
                    Loudness.applyGain(frame,if(i%200<100) 12f else -12f)
                    assertTrue(Loudness.peakDb(frame) in -16f..0f)
                    s.offer(frame)
                    val ms=(clock+(i+1)*10000000L-System.nanoTime())/1000000
                    if(ms>0)Thread.sleep(ms)
                    if(i%500==499){sample("frame="+(i+1));r.frames.clear()}
                }
                println("sent="+s.stats.framesSent+" dropped="+s.stats.framesDropped+" links="+s.stats.connections)
                assertTrue(s.stats.connections==1 && s.stats.framesDropped==0L)
            } finally {s.stop()}
            Thread.sleep(500);sample("end")
        }
    }
}
