package lolz.planetofangels.fossick

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.widget.Toast

object Shot {
    var bitmap: Bitmap? = null
    var jpeg: ByteArray? = null
    var open = false
    // set each time it opens, for the last step of the setup
    var used = false
    // a real screenshot, not a picture from the Files tab
    var screen = false
}

class AssistService : VoiceInteractionService() {
    override fun onReady() { super.onReady(); current = this }
    override fun onShutdown() { current = null; super.onShutdown() }

    companion object {
        private var current: AssistService? = null

        // The same as the corner swipe. Android only gives the screenshot together with the assist data, which is ignored.
        fun open(context: Context) {
            val service = current
            if (service != null) runCatching { service.showSession(Bundle(), VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT) }
            else Toast.makeText(context, "Choose Fossick as the digital assistant first", Toast.LENGTH_LONG).show()
        }
    }
}

class AssistSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?) = AssistSession(this)
}

class AssistSession(context: Context) : VoiceInteractionSession(context) {
    override fun onPrepareShow(args: Bundle?, showFlags: Int) {
        super.onPrepareShow(args, showFlags)
        setUiEnabled(false)
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        if (showFlags and SHOW_WITH_SCREENSHOT == 0) onHandleScreenshot(null)
    }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        if (Shot.open) {
            // already on screen, so don't put a second one on top
        } else if (screenshot == null) {
            Toast.makeText(context, "No screenshot. This app may block it, or \"Use screenshot\" is off in the assistant settings.", Toast.LENGTH_LONG).show()
        } else {
            val picture = screenshot.copy(Bitmap.Config.ARGB_8888, false)
            // reading starts while the finger is still down
            ScreenText.begin(context, picture)
            return Hold.ready({ launch(picture) }, { hide() })
        }
        hide()
    }

    private fun launch(picture: Bitmap) {
        Shot.bitmap = picture
        Shot.open = true
        Shot.screen = true
        val intent = Intent(context, CircleActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        val still = ActivityOptions.makeCustomAnimation(context, R.anim.still, R.anim.still).toBundle()
        runCatching { if (Build.VERSION.SDK_INT >= 35) startAssistantActivity(intent, still) else startAssistantActivity(intent) }
            // the launcher can end the session while the thumb is still rolling
            .recoverCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), still) }
            .onFailure { Shot.open = false; ScreenText.end() }
    }
}

// Android only accepts an assistant that also names a speech service. This one does nothing.
class NoRecognition : RecognitionService() {
    override fun onStartListening(intent: Intent?, callback: Callback?) {
        runCatching { callback?.error(android.speech.SpeechRecognizer.ERROR_CLIENT) }
    }
    override fun onCancel(callback: Callback?) {}
    override fun onStopListening(callback: Callback?) {}
}
