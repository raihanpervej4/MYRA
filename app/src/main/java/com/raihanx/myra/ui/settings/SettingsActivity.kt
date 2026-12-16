package com.raihanx.myra.ui.settings

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.raihanx.myra.R

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        com.raihanx.myra.util.ThemeManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        findViewById<android.view.View>(R.id.settingsContainer)?.let {
            com.raihanx.myra.util.ThemeManager.applyDynamicBackground(it)
        }
    }
}
