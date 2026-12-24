package io.github.hamzax82ik.pocketmic.core
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Test
import org.junit.Assert.assertTrue

class MarkerAudit {
    private fun until(test:()->Boolean) {
        repeat(1000) { if(test()) return; Thread.sleep(5) }
        throw AssertionError("state timed out")
    }
    @Test fun repeatedMutedReconnect() {
        val id=TestIdentity()
        val states=CopyOnWriteArrayList<SessionState>()
        fun threads()=Thread.getAllStackTraces().keys.count { it.name.startsWith("pocketmic-") }
        FakeReceiver(id.context) { FakeReceiver.ready(it) }.use { r ->
            val s=MicSession(SessionConfig(id.fingerprint,"dummy","dummy",AuthInfo("credential","dummy"),48000,
                retryDelaysMs=listOf(40)),TcpConnector(listOf("127.0.0.1"),r.port), { states+=it })
            fun count()=r.frames.count{it.type==MessageType.AUDIO}
            s.start()
            try {
                until { states.lastOrNull() is SessionState.Live }
                s.offer(ShortArray(480){1234})
                until { count()==1 }
                s.setMuted(true)
                until { states.last() is SessionState.Muted }
                val start=System.nanoTime()
                repeat(30) { i ->
                    r.cutConnection()
                    repeat(20){s.offer(ShortArray(480){28000})}
                    until { s.stats.connections>=i+2 && states.last() is SessionState.Muted }
                    assertTrue(r.hellos.last().muted)
                    assertTrue(count()==1)
                    if(i%5==4)println("reconnects="+(i+1)+" session threads="+threads())
                }
                println("30 recovery cycles ms="+(System.nanoTime()-start)/1000000)
                s.setMuted(false)
                until { states.last() is SessionState.Live }
                s.offer(ShortArray(480){5678})
                until { count()==2 }
                assertTrue(r.frames.filter {it.type==MessageType.AUDIO}.last().payload.last().toInt()==22)
            } finally { s.stop() }
            until { threads()==0 }
            println("session threads after stop="+threads())
        }
    }
    @Test fun lateReadyMustNotStart() {
        val id=TestIdentity()
        val states=CopyOnWriteArrayList<SessionState>()
        FakeReceiver(id.context) { FakeReceiver.ready(it) }.use { r ->
            val s=MicSession(SessionConfig(id.fingerprint,"dummy","dummy",AuthInfo("credential","dummy"),48000,
                giveUpAfterMs=200),Connector {Thread.sleep(600);java.net.Socket("127.0.0.1",r.port)}, { states+=it })
            s.start()
            try {
                until { states.any {it is SessionState.Live || it is SessionState.Stopped} }
                assertTrue("late success entered Live",states.last() is SessionState.Stopped)
            } finally {s.stop()}
        }
    }
}
