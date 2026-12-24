package io.github.hamzax82ik.pocketmic.core
import org.junit.Test
import java.util.concurrent.*
import java.nio.ByteBuffer
import java.io.File
import java.util.Base64
class ColdAudit {
 private val id=TestIdentity()
 private fun trial(rate:Int, group:String){
  var ready=0L
  FakeReceiver(id.context){val reply=FakeReceiver.ready(it,"dummy");ready=System.nanoTime();reply}.use {rx->
   val enc=Base64.getUrlEncoder().withoutPadding()
   val uri="pocketmic://pair?v=1&h=127.0.0.1&p="+rx.port+"&f="+enc.encodeToString(id.fingerprint)+"&t="+enc.encodeToString(ByteArray(16))
   val t=System.nanoTime()
   val proc=ProcessBuilder(File(System.getProperty("java.home"),"bin/java.exe").absolutePath,"-cp",File("../sender-cli/build/install/sender-cli/lib/*").absolutePath,"MainKt",uri,"4",rate.toString()).redirectErrorStream(true).start()
   try{
    var first=-1L
    while(proc.isAlive && System.nanoTime()-t<15000000000L){
     if(rx.frames.any{it.type==MessageType.AUDIO}){first=System.nanoTime();break}
     Thread.sleep(1)
    }
    check(proc.waitFor(12,TimeUnit.SECONDS))
    val report=proc.inputStream.bufferedReader().readLines().firstOrNull{it.startsWith("SENT ")}
    val seq=rx.frames.filter{it.type==MessageType.AUDIO}.map{ByteBuffer.wrap(it.payload).int}
    println("COLD $group $rate exit="+proc.exitValue()+" readyMs="+(ready-t)/1000000+" toFirstMs="+(first-ready)/1000000+" seq="+seq.firstOrNull()+" gaps="+seq.zipWithNext().sumOf{it.second-it.first-1}+" $report")
    check(seq.isNotEmpty() && proc.exitValue()==0)
   }finally{if(proc.isAlive)proc.destroy()}
  }
 }
 @Test fun cold(){
  val rates=listOf(16000,44100,48000)
  for(rate in rates) trial(rate,"single")
  val pool=Executors.newFixedThreadPool(6)
  try{repeat(2){(0..5).map{pool.submit{trial(rates[it%3],"six")}}.forEach{it.get()}}}finally{pool.shutdownNow()}
 }
}
