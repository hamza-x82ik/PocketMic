package io.github.hamzax82ik.pocketmic.core
import java.util.concurrent.*
import java.util.concurrent.locks.LockSupport
import java.nio.*
import org.junit.Test
class StartupAudit {
 private val id=TestIdentity()
 private fun until(f:()->Boolean){val end=System.nanoTime()+5000000000L;while(!f()){check(System.nanoTime()<end);Thread.sleep(1)}}
 private fun trial(rate:Int,group:String,burst:Int=0){
  val ready=CountDownLatch(1);val release=CountDownLatch(1)
  FakeReceiver(id.context){if(group=="slowReady")Thread.sleep(250);FakeReceiver.ready(it)}.use {rx->
   val s=MicSession(SessionConfig(id.fingerprint,"id","test",AuthInfo("credential","dummy"),rate),TcpConnector(listOf("127.0.0.1"),rx.port),{
    if(it is SessionState.Live){ready.countDown();if(burst>0)check(release.await(4,TimeUnit.SECONDS))}
   })
   val t=System.nanoTime();s.start()
   try {
    check(ready.await(5,TimeUnit.SECONDS))
    val start=System.nanoTime()
    fun offer(i:Int)=s.offer(ShortArray(rate/100){(i+1).toShort()})
    if(burst>0){repeat(burst){offer(it)};release.countDown()}
    else repeat(30){i->val due=start+i*10000000L;while(System.nanoTime()<due)LockSupport.parkNanos(due-System.nanoTime());offer(i)}
    val n=if(burst>0)burst else 30
    until{rx.frames.count{it.type==MessageType.AUDIO}+s.stats.framesDropped>=n}
    val first=rx.frames.first{it.type==MessageType.AUDIO}
    val seq=ByteBuffer.wrap(first.payload).int
    println("TRIAL $group $rate $burst "+(start-t)/1000000+" "+s.stats.framesDropped+" "+seq)
    if(burst>0) check(seq==maxOf(0,burst-10))
   }finally{release.countDown();s.stop()}
  }
 }
 @Test fun series(){
  val rates=listOf(16000,44100,48000)
  repeat(4){for(rate in rates)trial(rate,"solo")}
  for(rate in rates)trial(rate,"slowReady")
  val pool=Executors.newFixedThreadPool(6)
  try {repeat(4){(0..5).map{pool.submit{trial(rates[it%3],"six")}}.forEach{it.get()}}}finally{pool.shutdownNow()}
  for(rate in rates) for(n in listOf(10,20,21,27,31,47,28))trial(rate,"held",n)
 }
 @Test fun boundary(){
  for(rate in listOf(16000,44100,48000)) FakeReceiver(id.context){FakeReceiver.ready(it)}.use {rx->
   val ready=CountDownLatch(1)
   val s=MicSession(SessionConfig(id.fingerprint,"id","test",AuthInfo("credential","dummy"),rate,startMuted=true),TcpConnector(listOf("127.0.0.1"),rx.port),{if(it is SessionState.Muted) ready.countDown()})
   s.start()
   try{
    check(ready.await(5,TimeUnit.SECONDS));check(rx.hellos.first().muted)
    val asm=FrameAssembler(rate/100){s.offer(it)}
    s.setMuted(true);s.setMuted(true)
    val part=ShortArray(rate/200){12345};asm.add(part,part.size)
    s.setMuted(false)
    val fresh=ShortArray(rate/100){4000};asm.add(fresh,fresh.size)
    until{rx.frames.any{it.type==MessageType.AUDIO}}
    val data=ByteBuffer.wrap(rx.frames.first{it.type==MessageType.AUDIO}.payload).order(ByteOrder.LITTLE_ENDIAN)
    data.position(12)
    val old=List(rate/100){data.short}.count{it.toInt()==12345}
    println("BOUNDARY rate=$rate mutedSamplesReceived=$old")
   }finally{s.stop()}
  }
 }
}

