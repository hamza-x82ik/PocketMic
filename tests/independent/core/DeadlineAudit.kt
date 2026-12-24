package io.github.hamzax82ik.pocketmic.core

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.junit.Assert.assertTrue

class DeadlineAudit {
    @Test fun outageDeadlineIncludesPendingDial() {
        val done=CountDownLatch(1)
        val entered=CountDownLatch(1)
        val start=System.nanoTime()
        val s=MicSession(SessionConfig(ByteArray(32),"dummy","dummy",AuthInfo("credential","dummy"),48000),
            Connector {
                entered.countDown()
                Thread.sleep(3000)
                throw IOException("offline")
            }, { if(it is SessionState.Stopped) done.countDown() })
        s.start()
        try {
            assertTrue(entered.await(2,TimeUnit.SECONDS))
            assertTrue(done.await(75,TimeUnit.SECONDS))
            val elapsed=(System.nanoTime()-start)/1000000
            println("stop after $elapsed ms")
            assertTrue("60s deadline with 500ms scheduling margin, took $elapsed ms",elapsed<=60500)
        } finally { s.stop() }
    }

    @Test fun stopDuringDial() {
        val entered=CountDownLatch(1)
        val done=CountDownLatch(1)
        val release=CountDownLatch(1)
        val s=MicSession(SessionConfig(ByteArray(32),"dummy","dummy",AuthInfo("credential","dummy"),48000),
            Connector { entered.countDown(); release.await(5,TimeUnit.SECONDS); throw IOException("offline") },
            { if(it is SessionState.Stopped) done.countDown() })
        s.start()
        try {
            assertTrue(entered.await(2,TimeUnit.SECONDS))
            s.stop()
            assertTrue("session thread still dialing one second after stop",done.await(1,TimeUnit.SECONDS))
        } finally { release.countDown(); s.stop() }
    }
}
