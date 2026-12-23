package com.respondo.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.respondo.app.core.DiagLog
import com.respondo.app.ui.MainViewModel
import com.respondo.app.ui.RespondoRoot
import com.respondo.app.ui.theme.RespondoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockIfAlert(intent)
        val transparent = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(transparent), navigationBarStyle = SystemBarStyle.dark(transparent))
        setContent {
            val vm: MainViewModel = viewModel()
            val st by vm.settings.collectAsStateWithLifecycle()
            RespondoTheme(st.theme) { RespondoRoot(vm) }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as RespondoApp).audioMonitor.update(ui = true)
        DiagLog.log("UI", "activity started; checking for overdue deadlines")
        (application as RespondoApp).engine.tick()
    }

    override fun onStop() {
        (application as RespondoApp).audioMonitor.update(ui = false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showOverLockIfAlert(intent)
    }

    /** Only when opened from a check-in/alarm notification do we appear above the lock screen. */
    private fun showOverLockIfAlert(i: Intent?) {
        if (i?.getBooleanExtra("alert", false) == true) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
    }
}
