import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import io.github.hamzax82ik.pocketmic.core.SessionState
import io.github.hamzax82ik.pocketmic.ui.*
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Test
class MatrixAudit {
 @Test fun cases(){
 val dir=File("build/matrix");dir.mkdirs()
 for((w,h) in listOf(320 to 700,360 to 640,360 to 800,412 to 915))for(scale in listOf(1f,1.6f,2f))for(m in listOf(false,true)){
 val app=SampleBackend()
 val nav=Navigator(app)
 app.microphoneOn=true
 app.muted=m
 app.state=if(m) SessionState.Muted("Example PC") else SessionState.Live("Example PC")
 val scene=ImageComposeScene(w,h,Density(1f,scale)){PocketMicTheme(true,font=roboto){PhoneScreens(app,nav,statusBar)}}
 var image=scene.render(0)
 repeat(24){image=scene.render((it+1)*50000000L)}
 File(dir,"$w-$h-$scale-$m.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
 scene.close()
 }
 }
}
