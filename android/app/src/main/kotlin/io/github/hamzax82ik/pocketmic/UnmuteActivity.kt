package io.github.hamzax82ik.pocketmic

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * An invisible window that only unmutes. The Unmute button in the notification opens it, because
 * Android asks for the PIN or the finger before it opens a window on a locked phone. So nobody can
 * switch the microphone on without unlocking the phone. Mute and Stop never need this.
 *
 * Entering the PIN can take long. So this window remembers for which session Unmute was pressed. If
 * that one is over, nothing happens, and a newer session keeps its Mute.
 */
class UnmuteActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val session = intent.data?.schemeSpecificPart
        val keyguard = getSystemService(KeyguardManager::class.java)
        lifecycleScope.launch {
            // Right after the PIN, it can take Android a moment to call the phone unlocked.
            val unlocked = withTimeoutOrNull(3000) {
                while (keyguard.isDeviceLocked) delay(50)
                true
            }
            // The service checks both again, at the moment when it unmutes.
            if (unlocked == true && session == MicService.session) MicService.setMuted(this@UnmuteActivity, false, session)
            finish()
        }
    }

    companion object {
        fun intent(context: Context, session: String): Intent = Intent(context, UnmuteActivity::class.java)
            .setData(MicService.sessionUri(session))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
