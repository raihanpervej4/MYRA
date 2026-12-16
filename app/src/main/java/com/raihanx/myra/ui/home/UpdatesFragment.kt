package com.raihanx.myra.ui.home

import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.raihanx.myra.databinding.FragmentUpdatesBinding
import com.raihanx.myra.devstudio.ui.DeveloperStudioActivity

class UpdatesFragment : Fragment() {

    private var _binding: FragmentUpdatesBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentUpdatesBinding.inflate(inflater, container, false)
        renderFeatureUpdates()
        return binding.root
    }

    private data class FeatureNotice(val feature: String, val title: String, val details: String, val kind: String = "FEATURE")

    private fun renderFeatureUpdates() {
        val list = binding.updatesList
        list.removeAllViews()

        // Action Card: Open MYRA Developer Studio
        val studioCard = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            background = androidx.core.content.ContextCompat.getDrawable(requireContext(), com.raihanx.myra.R.drawable.bg_myra_pill_card)
            setPadding(dp(18), dp(16), dp(18), dp(16))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14)
            }
        }
        studioCard.addView(TextView(requireContext()).apply {
            text = "MYRA AUTONOMOUS DEVELOPER STUDIO"
            textSize = 11.5f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(themeColor(com.raihanx.myra.R.attr.themeAccent))
        })
        studioCard.addView(TextView(requireContext()).apply {
            text = "Voice-controlled Android App & 3D Website IDE"
            textSize = 14.5f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(themeColor(com.raihanx.myra.R.attr.themeTextPrimary))
            setPadding(0, dp(6), 0, dp(8))
        })
        studioCard.addView(MaterialButton(requireContext()).apply {
            text = "Open Developer Studio"
            isAllCaps = false
            setOnClickListener {
                startActivity(Intent(requireContext(), DeveloperStudioActivity::class.java))
            }
        })
        list.addView(studioCard)

        val features = listOf(
            FeatureNotice("Virtual Avatar", "Audio-driven viseme lip sync", "MYRA's animated virtual companion syncs mouth shapes to live PCM speech frequencies, blinks naturally, breathes, and reacts to IDLE, LISTENING, THINKING, and SPEAKING states."),
            FeatureNotice("Emotional Brain", "Permanent human-like personality", "Emotional awareness, adaptive tone, contextual memory, and natural warmth are permanently active with zero manual modes."),
            FeatureNotice("YouTube Skip", "Skip video, ads & seek", "Say 'skip video', 'video skip kor', 'skip ad', or 'skip 10 seconds' to control YouTube hands-free."),
            FeatureNotice("WhatsApp & Companion", "Auto-Reply & Smart Speak", "Configure WhatsApp AI Auto-Reply listener and Smart Companion battery/reminder prompts in Settings."),
            FeatureNotice("Developer Studio", "Terminal, Gradle APK & Web Preview", "Create Kotlin/Android apps and Three.js websites, run real shell/Termux commands, preview live sites, export ZIPs, and manage APKs.")
        )
        features.forEach { feature ->
            val card = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                background = androidx.core.content.ContextCompat.getDrawable(requireContext(), com.raihanx.myra.R.drawable.bg_myra_pill_card)
                setPadding(dp(18), dp(16), dp(18), dp(16))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(12)
                }
            }
            card.addView(TextView(requireContext()).apply {
                text = feature.feature.uppercase()
                textSize = 11.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(themeColor(com.raihanx.myra.R.attr.themeAccent))
            })
            card.addView(TextView(requireContext()).apply {
                text = feature.title
                textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(themeColor(com.raihanx.myra.R.attr.themeTextPrimary))
                setPadding(0, dp(6), 0, dp(4))
            })
            card.addView(TextView(requireContext()).apply {
                text = feature.details
                textSize = 13f
                setTextColor(themeColor(com.raihanx.myra.R.attr.themeTextMuted))
                setLineSpacing(dp(2).toFloat(), 1f)
            })
            list.addView(card)
        }
    }

    private fun themeColor(attribute: Int): Int {
        val value = TypedValue()
        requireContext().theme.resolveAttribute(attribute, value, true)
        return value.data
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        com.raihanx.myra.util.ThemeManager.applyDynamicBackground(binding.root)
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            com.raihanx.myra.util.ThemeManager.applyDynamicBackground(binding.root)
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _binding != null) {
            binding.root.visibility = View.VISIBLE
            com.raihanx.myra.util.ThemeManager.applyDynamicBackground(binding.root)
        } else if (hidden && _binding != null) {
            binding.root.visibility = View.GONE
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
