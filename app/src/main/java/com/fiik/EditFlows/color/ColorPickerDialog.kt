package com.fiik.EditFlows.color

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import com.fiik.EditFlows.R
import com.fiik.EditFlows.databinding.DialogColorPickerBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt

/**
 * Diálogo de cor: HSV + transparência + hex + paleta rápida.
 * Aplica a cor somente ao confirmar, para o usuário poder experimentar.
 */
object ColorPickerDialog {
    private val palette = intArrayOf(
        0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0x80FFFFFF.toInt(), 0x80000000.toInt(),
        0xFFF44336.toInt(), 0xFFFF7043.toInt(), 0xFFFF9800.toInt(), 0xFFFFC107.toInt(),
        0xFFFFEB3B.toInt(), 0xFFCDDC39.toInt(), 0xFF8BC34A.toInt(), 0xFF4CAF50.toInt(),
        0xFF009688.toInt(), 0xFF00BCD4.toInt(), 0xFF2196F3.toInt(), 0xFF3F51B5.toInt(),
        0xFF673AB7.toInt(), 0xFF9C27B0.toInt(), 0xFFE91E63.toInt(), 0xFF795548.toInt(),
        0xFF9E9E9E.toInt(), 0xFF607D8B.toInt()
    )

    fun show(context: Context, titleRes: Int, initialColor: Int, onColorSelected: (Int) -> Unit) {
        val binding = DialogColorPickerBinding.inflate(LayoutInflater.from(context))
        val picker = binding.colorPicker
        val density = context.resources.displayMetrics.density
        val swatchViews = mutableListOf<View>()
        var syncing = false

        fun swatchDrawable(color: Int, selected: Boolean): GradientDrawable {
            return GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
                setStroke(
                    ((if (selected) 3f else 1f) * density).roundToInt(),
                    if (selected) 0xFFFFFFFF.toInt() else 0x33FFFFFF
                )
            }
        }

        fun updateSwatchSelection(color: Int) {
            palette.forEachIndexed { index, swatch ->
                swatchViews.getOrNull(index)?.background = swatchDrawable(
                    swatch,
                    (swatch == color)
                )
            }
        }

        fun updatePreview(color: Int) {
            binding.colorPreview.background = GradientDrawable().apply {
                cornerRadius = 10f * density
                setColor(color)
                setStroke((1f * density).roundToInt(), 0x66FFFFFF)
            }
        }

        fun syncFromPicker(color: Int) {
            syncing = true
            val hex = ColorHex.format(color)
            if (binding.hexInput.text?.toString() != hex) {
                binding.hexInput.setText(hex)
                binding.hexInput.setSelection(hex.length)
            }
            binding.hexLayout.error = null
            updatePreview(color)
            updateSwatchSelection(color)
            syncing = false
        }

        picker.setColor(initialColor)
        syncFromPicker(initialColor)

        picker.onColorChanged = { color -> syncFromPicker(color) }

        binding.hexInput.doAfterTextChanged { editable ->
            if (syncing) return@doAfterTextChanged
            val parsed = ColorHex.parse(editable?.toString())
            if (parsed != null) {
                binding.hexLayout.error = null
                picker.setColor(parsed)
                updatePreview(parsed)
                updateSwatchSelection(parsed)
            } else if ((editable?.length ?: 0) >= 8) {
                binding.hexLayout.error = context.getString(R.string.invalid_color)
            }
        }

        palette.forEach { color ->
            val swatch = View(context)
            val size = (34f * density).roundToInt()
            val margin = (3f * density).roundToInt()
            val params = LinearLayout.LayoutParams(size, size)
            params.marginEnd = margin
            swatch.layoutParams = params
            swatch.contentDescription = ColorHex.format(color)
            swatch.background = swatchDrawable(color, color == initialColor)
            swatch.setOnClickListener {
                picker.setColor(color)
                syncFromPicker(color)
            }
            binding.swatchRow.addView(swatch)
            swatchViews += swatch
        }

        MaterialAlertDialogBuilder(context)
            .setTitle(titleRes)
            .setView(binding.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.apply) { _, _ ->
                onColorSelected(picker.currentColor())
            }
            .show()
    }
}
