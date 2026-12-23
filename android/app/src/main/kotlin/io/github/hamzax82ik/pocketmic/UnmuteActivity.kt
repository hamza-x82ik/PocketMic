package io.github.hamzax82ik.pocketmic

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import io.github.hamzax82ik.pocketmic.core.SessionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * An invisible window that only unmutes. The Unmute button in the notification opens it, because
 * Android asks for the PIN or the finger before it opens a window on a locked phone. So nobody can
 * switch the microphone on without unlocking the phone. Mute and Stop never need this.
 */
class UnmuteActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val keyguard = getSystemService(KeyguardManager::class.java)
        lifecycleScope.launch {
            // Right after the PIN, it can take Android a moment to call the phone unlocked.
            val unlocked = withTimeoutOrNull(3000) {
                while (keyguard.isDeviceLocked) delay(50)
                true
            }
            if (unlocked == true && MicService.state.value !is SessionState.Stopped) MicService.setMuted(this@UnmuteActivity, false)
            finish()
        }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, UnmuteActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
