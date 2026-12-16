package com.raihanx.myra.devstudio.terminal

import android.app.Service
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Receives asynchronous command results returned by Termux RUN_COMMAND PendingIntent.
 */
class TermuxResultService : Service() {

    data class TermuxExecResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
        val errMsg: String
    )

    companion object {
        const val EXTRA_RESULT = "result"
        private val _results = MutableSharedFlow<TermuxExecResult>(extraBufferCapacity = 16)
        val results: SharedFlow<TermuxExecResult> = _results.asSharedFlow()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultBundle = intent?.getBundleExtra(EXTRA_RESULT)
        if (resultBundle != null) {
            val exitCode = resultBundle.getInt("exitCode", -1)
            val stdout = resultBundle.getString("stdout").orEmpty()
            val stderr = resultBundle.getString("stderr").orEmpty()
            val errMsg = resultBundle.getString("errmsg").orEmpty()
            _results.tryEmit(TermuxExecResult(exitCode, stdout, stderr, errMsg))
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
