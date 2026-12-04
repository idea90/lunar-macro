package dev.fischmacro

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle

/** Invisible activity: asks for screen-recording consent, starts the macro (paused if asked), then closes. */
class ProjectionActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ && resultCode == RESULT_OK && data != null) {
            startForegroundService(Intent(this, MacroService::class.java)
                .putExtra(MacroService.EXTRA_CODE, resultCode)
                .putExtra(MacroService.EXTRA_DATA, data)
                .putExtra(MacroService.EXTRA_START_PAUSED, intent.getBooleanExtra(MacroService.EXTRA_START_PAUSED, false)))
        } else {
            TapService.instance?.setStatus("Recording denied")
        }
        finish()
    }

    companion object { private const val REQ = 7 }
}
