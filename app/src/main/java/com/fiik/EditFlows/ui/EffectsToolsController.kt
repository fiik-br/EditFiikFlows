package com.fiik.EditFlows.ui

import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import com.fiik.EditFlows.EditorViewModel
import com.fiik.EditFlows.R
import com.fiik.EditFlows.databinding.ActivityMainBinding
import com.fiik.EditFlows.effects.EffectType
import com.fiik.EditFlows.effects.TextEffect
import com.fiik.EditFlows.model.TextLayer
import com.google.android.material.slider.Slider
import kotlin.math.roundToInt

/** Painel de efeitos: adiciona, remove e ajusta início/duração de cada efeito. */
class EffectsToolsController(
    private val binding: ActivityMainBinding,
    private val viewModel: EditorViewModel
) {
    private val panel = binding.toolsEffects
    private val rows = mutableMapOf<Long, EffectRow>()
    private var signature: String? = null
    private var currentLayerId: Long? = null
    private var updating = false
    private val density = binding.root.resources.displayMetrics.density

    private val buttons = mapOf(
        R.id.effectTypewriterButton to EffectType.TYPEWRITER,
        R.id.effectAppearButton to EffectType.APPEAR,
        R.id.effectFadeInButton to EffectType.FADE_IN,
        R.id.effectFadeOutButton to EffectType.FADE_OUT,
        R.id.effectSlideInButton to EffectType.SLIDE_IN,
        R.id.effectZoomPopButton to EffectType.ZOOM_POP,
        R.id.effectBounceButton to EffectType.BOUNCE
    )

    init {
        buttons.forEach { (buttonId, type) ->
            panel.root.findViewById<View>(buttonId).setOnClickListener {
                if (currentLayerId != null) viewModel.addEffect(type)
            }
        }
    }

    fun render(layer: TextLayer?, totalDurationMs: Long) {
        if (layer == null) {
            clear()
            return
        }
        val newSignature = layer.effects.joinToString { "${it.id}:${it.type}:${it.enabled}" } +
            "|$totalDurationMs|${layer.id}"
        if (newSignature != signature || currentLayerId != layer.id) {
            rebuild(layer, totalDurationMs)
            signature = newSignature
            currentLayerId = layer.id
        } else {
            updating = true
            layer.effects.forEach { effect -> rows[effect.id]?.bind(effect, totalDurationMs) }
            updating = false
        }
        panel.effectsEmpty.isVisible = layer.effects.isEmpty()
    }

    private fun clear() {
        panel.effectRows.removeAllViews()
        rows.clear()
        signature = null
        currentLayerId = null
        panel.effectsEmpty.isVisible = true
    }

    private fun rebuild(layer: TextLayer, totalDurationMs: Long) {
        panel.effectRows.removeAllViews()
        rows.clear()
        layer.effects.forEach { effect ->
            val row = EffectRow(effect.id)
            val view = row.createView(totalDurationMs, layer)
            row.bind(effect, totalDurationMs)
            panel.effectRows.addView(view)
            rows[effect.id] = row
        }
    }

    private inner class EffectRow(private val effectId: Long) {
        private var startMs = 0L
        private var durationMs = 0L
        private lateinit var startLabel: TextView
        private lateinit var durationLabel: TextView
        private lateinit var startSlider: Slider
        private lateinit var durationSlider: Slider

        fun createView(totalDurationMs: Long, layer: TextLayer): View {
            val context = panel.root.context
            val maxSeconds = (totalDurationMs / 1000f).coerceAtLeast(0.1f)
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(0xFF24242B.toInt())
                    cornerRadius = 8f * density
                }
                setPadding(dp(12), dp(8), dp(12), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }

            val header = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            val name = TextView(context).apply {
                text = layer.effects.firstOrNull { it.id == effectId }
                    ?.type?.let(::labelFor)
                    ?: context.getString(R.string.effect_fallback)
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 14f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val remove = TextView(context).apply {
                text = "×"
                setTextColor(0xFFFF8A9A.toInt())
                textSize = 22f
                setPadding(dp(8), 0, dp(8), 0)
                setOnClickListener { viewModel.removeEffect(effectId) }
            }
            header.addView(name)
            header.addView(remove)
            container.addView(header)

            startLabel = TextView(context).apply { textColorSetup() }
            startSlider = Slider(context).apply {
                valueFrom = 0f
                valueTo = maxSeconds
                addOnChangeListener { _, value, fromUser ->
                    if (fromUser && !updating) {
                        val safeValue = value.coerceIn(valueFrom, valueTo)
                        startMs = secondsToMs(safeValue)
                        startLabel.text = context.getString(R.string.effect_start, safeValue)
                        viewModel.updateEffect(effectId, startMs, durationMs)
                    }
                }
            }
            durationLabel = TextView(context).apply { textColorSetup() }
            durationSlider = Slider(context).apply {
                valueFrom = 0.1f
                valueTo = maxSeconds
                addOnChangeListener { _, value, fromUser ->
                    if (fromUser && !updating) {
                        val safeValue = value.coerceIn(valueFrom, valueTo)
                        durationMs = secondsToMs(safeValue)
                        durationLabel.text = context.getString(R.string.effect_duration, safeValue)
                        viewModel.updateEffect(effectId, startMs, durationMs)
                    }
                }
            }
            container.addView(startLabel)
            container.addView(startSlider)
            container.addView(durationLabel)
            container.addView(durationSlider)
            return container
        }

        fun bind(effect: TextEffect, totalDurationMs: Long) {
            startMs = effect.startMs
            durationMs = effect.durationMs
            val maxSeconds = (totalDurationMs / 1000f).coerceAtLeast(0.1f)
            startSlider.valueTo = maxSeconds
            durationSlider.valueTo = maxSeconds
            startSlider.value = (effect.startMs / 1000f).coerceIn(0f, maxSeconds)
            durationSlider.value = (effect.durationMs / 1000f).coerceIn(0.1f, maxSeconds)
            startLabel.text = panel.root.context.getString(
                R.string.effect_start,
                effect.startMs / 1000f
            )
            durationLabel.text = panel.root.context.getString(
                R.string.effect_duration,
                effect.durationMs / 1000f
            )
        }

        private fun TextView.textColorSetup() {
            setTextColor(0xFFB8B8C0.toInt())
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun labelFor(type: EffectType): String {
        val resId = when (type) {
            EffectType.TYPEWRITER -> R.string.effect_typewriter
            EffectType.APPEAR -> R.string.effect_appear
            EffectType.FADE_IN -> R.string.effect_fade_in
            EffectType.FADE_OUT -> R.string.effect_fade_out
            EffectType.SLIDE_IN -> R.string.effect_slide_in
            EffectType.ZOOM_POP -> R.string.effect_zoom_pop
            EffectType.BOUNCE -> R.string.effect_bounce
        }
        return panel.root.context.getString(resId)
    }

    private fun secondsToMs(seconds: Float): Long = (seconds * 1000f).roundToInt().toLong()

    private fun dp(value: Int): Int = (value * density).roundToInt()
}
