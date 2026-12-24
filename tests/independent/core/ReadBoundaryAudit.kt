package io.github.hamzax82ik.pocketmic.core
import java.nio.*
import java.util.concurrent.*
import org.junit.Test
class ReadBoundaryAudit {
 @Test fun heldRead(){
  val id=TestIdentity()
  for(rate in listOf(16000,44100,48000)) FakeReceiver(id.context){FakeReceiver.ready(it)}.use {rx->
   val live=CountDownLatch(1); val muted=CountDownLatch(1)
   val s=MicSession(SessionConfig(id.fingerprint,"id","test",AuthInfo("credential","dummy"),rate,startMuted=true),TcpConnector(listOf("127.0.0.1"),rx.port),{
    if(it is SessionState.Muted)muted.countDown()
    if(it is SessionState.Live)live.countDown()
   })
   val filled=CountDownLatch(1);val release=CountDownLatch(1);val end=CountDownLatch(1)
   val recorder=object:Recorder{
    var n=0
    override fun start(){}
    override fun read(buffer:ShortArray):Int{
     n++
     if(n==1){buffer.fill(12345);filled.countDown();check(release.await(4,TimeUnit.SECONDS))}
     else if(n<=12){buffer.fill(4000);Thread.sleep(10)}
     else{end.await(4,TimeUnit.SECONDS);return -1}
     return buffer.size
    }
    override fun stop(){end.countDown()}
    override fun release(){}
   }
   val capture=CaptureLoop(recorder,rate,{null})
   s.start()
   try{
    check(muted.await(4,TimeUnit.SECONDS))
    capture.start(onFrame={s.offer(it)},onFailed={})
    check(filled.await(3,TimeUnit.SECONDS));check(rx.frames.none{it.type==MessageType.AUDIO})
    s.setMuted(false);check(live.await(3,TimeUnit.SECONDS));release.countDown()
    val deadline=System.nanoTime()+3000000000L
    while(rx.frames.count{it.type==MessageType.AUDIO}<12 && System.nanoTime()<deadline) Thread.sleep(3)
    val values=rx.frames.filter{it.type==MessageType.AUDIO}.flatMap{
     val b=ByteBuffer.wrap(it.payload).order(ByteOrder.LITTLE_ENDIAN);b.position(12)
     List(b.remaining()/2){b.short.toInt()}
    }
    println("HELD_READ rate=$rate muted="+values.count{it==12345}+" fresh="+values.count{it==4000})
    check(values.any{it==4000});if(values.contains(12345))violations++
   }finally{release.countDown();capture.stop();end.countDown();s.stop();check(capture.awaitReleased(2000))}
  }
  check(violations==0){"Muted audio delivered at $violations rates"}
 }
 private var violations=0
}
