package com.raihanx.myra.ui.settings

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.raihanx.myra.JarvisApp
import com.raihanx.myra.data.model.GeminiConstants
import com.raihanx.myra.databinding.ActivityPersonaBinding
import com.raihanx.myra.util.ThemeManager

class PersonaActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPersonaBinding
    private val preferences by lazy { JarvisApp.instance.preferences }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityPersonaBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemeManager.applyDynamicBackground(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        loadInitialState()
        setupListeners()
    }

    private fun loadInitialState() {
        binding.etUserName.setText(preferences.userName.ifBlank { "RaihanOfficial7" })
        selectVoice(preferences.voice)
        updateVoicePreview()
        binding.scrollPersona.post { binding.scrollPersona.scrollTo(0, 0) }
    }

    private fun setupListeners() {
        binding.etUserName.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = updateVoicePreview()
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.rgVoiceGroup.setOnCheckedChangeListener { _, _ ->
            updateVoicePreview()
        }

        binding.btnActivatePersona.setOnClickListener {
            saveAndApply()
        }
    }

    private fun updateVoicePreview() {
        if (!::binding.isInitialized) return
        val operator = binding.etUserName.text?.toString()?.trim().takeUnless { it.isNullOrBlank() } ?: "RaihanOfficial7"
        binding.tvPersonaPreview.text = "MYRA Core · Voice: ${getSelectedVoice()}"
        binding.tvPersonaGreeting.text = "Ready to build and converse with you, $operator."
    }

    private fun selectVoice(voiceName: String) {
        when (voiceName.lowercase()) {
            "aoede" -> binding.rbVoiceAoede.isChecked = true
            "kore" -> binding.rbVoiceKore.isChecked = true
            "fenrir" -> binding.rbVoiceFenrir.isChecked = true
            "charon" -> binding.rbVoiceCharon.isChecked = true
            "leda" -> binding.rbVoiceLeda.isChecked = true
            "orus" -> binding.rbVoiceOrus.isChecked = true
            "zephyr" -> binding.rbVoiceZephyr.isChecked = true
            else -> binding.rbVoicePuck.isChecked = true
        }
    }

    private fun getSelectedVoice(): String {
        return when {
            binding.rbVoiceAoede.isChecked -> "Aoede"
            binding.rbVoiceKore.isChecked -> "Kore"
            binding.rbVoiceFenrir.isChecked -> "Fenrir"
            binding.rbVoiceCharon.isChecked -> "Charon"
            binding.rbVoiceLeda.isChecked -> "Leda"
            binding.rbVoiceOrus.isChecked -> "Orus"
            binding.rbVoiceZephyr.isChecked -> "Zephyr"
            else -> "Puck"
        }
    }

    private fun saveAndApply() {
        val userName = binding.etUserName.text?.toString()?.trim()
        preferences.userName = if (!userName.isNullOrBlank()) userName else "RaihanOfficial7"
        val voice = getSelectedVoice()
        preferences.voice = voice
        preferences.personality = GeminiConstants.PERSONALITY_MYRA_CORE

        Toast.makeText(
            this,
            "Saved MYRA Voice: $voice",
            Toast.LENGTH_SHORT
        ).show()

        finish()
    }
}
