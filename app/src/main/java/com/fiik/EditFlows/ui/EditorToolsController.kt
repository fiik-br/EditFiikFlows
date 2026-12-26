package com.fiik.EditFlows.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.AdapterView
import androidx.core.widget.doAfterTextChanged
import com.fiik.EditFlows.EditorViewModel
import com.fiik.EditFlows.R
import com.fiik.EditFlows.color.ColorHex
import com.fiik.EditFlows.color.ColorPickerDialog
import com.fiik.EditFlows.databinding.ActivityMainBinding
import com.fiik.EditFlows.model.LayerTextAlign
import com.fiik.EditFlows.model.TextLayer
import com.fiik.EditFlows.text.FontCatalog
import com.fiik.EditFlows.text.FontSpinnerAdapter
import com.fiik.EditFlows.text.TypefaceProvider
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputLayout
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt

class EditorToolsController(
    private val binding: ActivityMainBinding,
    private val viewModel: EditorViewModel
) {
    private var updatingControls = false
    private var currentLayerId: Long? = null
    private val typefaces = TypefaceProvider(binding.root.context)

    init {
        setupTabs()
        setupTextControls()
        setupStyleControls()
        setup3dControls()
        bindFontAdapter()
        showPanel(R.id.perspectiveTabButton)
    }

    fun render(layer: TextLayer?, imageUnit: Float) {
        if (layer == null || imageUnit <= 0f) {
            currentLayerId = null
            return
        }
        if (currentLayerId != layer.id) {
            currentLayerId = layer.id
            binding.toolTabs.check(R.id.perspectiveTabButton)
            showPanel(R.id.perspectiveTabButton)
        }
        updatingControls = true
        try {
            bindTextControls(layer, imageUnit)
            bindStyleControls(layer)
            bind3dControls(layer, imageUnit)
        } finally {
            updatingControls = false
        }
    }

    private fun setupTabs() {
        binding.toolTabs.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) showPanel(checkedId)
        }
    }

    private fun showPanel(checkedId: Int) {
        binding.toolsText.root.visibility = visibleIf(checkedId == R.id.textTabButton)
        binding.toolsStyle.root.visibility = visibleIf(checkedId == R.id.styleTabButton)
        binding.tools3d.root.visibility = visibleIf(checkedId == R.id.perspectiveTabButton)
        binding.toolsEffects.root.visibility = visibleIf(checkedId == R.id.effectsTabButton)
    }

    private fun visibleIf(visible: Boolean) = if (visible) View.VISIBLE else View.GONE

    private fun setupTextControls() {
        binding.toolsText.contentInput.doAfterTextChanged { editable ->
            if (!updatingControls) {
                viewModel.updateSelected { it.copy(text = editable?.toString().orEmpty()) }
            }
        }
        binding.toolsText.fontSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (!updatingControls) {
                    val font = FontCatalog.all.getOrNull(position) ?: return
                    viewModel.updateSelected { it.copy(fontFamily = font.id) }
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        binding.toolsText.textSizeSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !updatingControls) {
                viewModel.updateSelected { it.copy(textSizePx = value) }
            }
        }
        binding.toolsText.alignmentGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || updatingControls) return@addOnButtonCheckedListener
            val alignment = when (checkedId) {
                R.id.alignLeftButton -> LayerTextAlign.LEFT
                R.id.alignCenterButton -> LayerTextAlign.CENTER
                R.id.alignRightButton -> LayerTextAlign.RIGHT
                else -> return@addOnButtonCheckedListener
            }
            viewModel.updateSelected { it.copy(alignment = alignment) }
        }
        binding.toolsText.boldCheckBox.setOnCheckedChangeListener { _, checked ->
            if (!updatingControls) viewModel.updateSelected { it.copy(bold = checked) }
        }
        binding.toolsText.italicCheckBox.setOnCheckedChangeListener { _, checked ->
            if (!updatingControls) viewModel.updateSelected { it.copy(italic = checked) }
        }
    }

    private fun bindFontAdapter() {
        binding.toolsText.fontSpinner.adapter = FontSpinnerAdapter(
            binding.root.context,
            FontCatalog.all,
            typefaces
        )
    }

    private fun setupStyleControls() {
        binding.toolsStyle.eyedropperButton.setOnClickListener { toggleEyedropper() }
        binding.toolsStyle.maskBrushButton.setOnClickListener { toggleMaskBrush() }
        binding.toolsStyle.maskSizeSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !updatingControls) {
                binding.editorView.maskBrushRadiusPx = value
                binding.toolsStyle.maskSizeValue.text =
                    binding.root.context.getString(R.string.mask_size, value.roundToInt())
            }
        }
        binding.toolsStyle.maskEraseCheckBox.setOnCheckedChangeListener { _, checked ->
            if (!updatingControls) binding.editorView.maskErase = checked
        }
        binding.toolsStyle.maskEffectCheckBox.setOnCheckedChangeListener { _, checked ->
            if (!updatingControls) viewModel.setMaskEffectEnabled(checked)
        }
        binding.toolsStyle.maskSelectAllButton.setOnClickListener {
            viewModel.selectAllMask()
            binding.editorView.setMask(viewModel.mask, viewModel.maskEffectEnabled)
        }
        binding.toolsStyle.maskInvertButton.setOnClickListener {
            viewModel.invertMask()
            binding.editorView.setMask(viewModel.mask, viewModel.maskEffectEnabled)
        }
        binding.toolsStyle.maskFeatherButton.setOnClickListener {
            viewModel.featherMask()
            binding.editorView.setMask(viewModel.mask, viewModel.maskEffectEnabled)
        }
        binding.toolsStyle.maskClearButton.setOnClickListener {
            if (!updatingControls) {
                viewModel.clearMask()
                if (binding.editorView.maskBrushActive) {
                    binding.editorView.maskBrushActive = false
                    binding.toolsStyle.maskBrushButton.isChecked = false
                }
                binding.editorView.setMask(viewModel.mask, viewModel.maskEffectEnabled)
            }
        }
        fun applyHexLive(input: android.widget.EditText, apply: (Int) -> Unit) {
            input.doAfterTextChanged { editable ->
                if (updatingControls) return@doAfterTextChanged
                ColorHex.parse(editable?.toString())?.let(apply)
            }
        }
        applyHexLive(binding.toolsStyle.colorInput) { color ->
            viewModel.updateSelected { it.copy(color = color) }
        }
        applyHexLive(binding.toolsStyle.outlineColorInput) { color ->
            viewModel.updateSelected { it.copy(outlineColor = color) }
        }
        binding.toolsStyle.colorPreview.setOnClickListener {
            val layer = selectedLayer() ?: return@setOnClickListener
            ColorPickerDialog.show(
                binding.root.context,
                R.string.text_color_title,
                layer.color
            ) { color ->
                viewModel.updateSelected { it.copy(color = color) }
            }
        }
        binding.toolsStyle.outlineColorPreview.setOnClickListener {
            val layer = selectedLayer() ?: return@setOnClickListener
            ColorPickerDialog.show(
                binding.root.context,
                R.string.outline_color_title,
                layer.outlineColor
            ) { color ->
                viewModel.updateSelected { it.copy(outlineColor = color) }
            }
        }
        binding.toolsStyle.applyColorButton.setOnClickListener {
            if (updatingControls) return@setOnClickListener
            applyColor(
                binding.toolsStyle.colorInput.text?.toString(),
                binding.toolsStyle.colorLayout
            ) { color -> viewModel.updateSelected { it.copy(color = color) } }
        }
        binding.toolsStyle.applyOutlineColorButton.setOnClickListener {
            if (updatingControls) return@setOnClickListener
            applyColor(
                binding.toolsStyle.outlineColorInput.text?.toString(),
                binding.toolsStyle.outlineColorLayout
            ) { color -> viewModel.updateSelected { it.copy(outlineColor = color) } }
        }
        binding.toolsStyle.outlineCheckBox.setOnCheckedChangeListener { _, checked ->
            if (!updatingControls) {
                viewModel.updateSelected {
                    it.copy(
                        outlineWidthPx = if (checked) {
                            if (it.outlineWidthPx > 0f) it.outlineWidthPx else it.textSizePx * 0.04f
                        } else {
                            0f
                        }
                    )
                }
            }
        }
        binding.toolsStyle.outlineWidthSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !updatingControls) {
                viewModel.updateSelected { it.copy(outlineWidthPx = value) }
            }
        }
        binding.toolsStyle.shadowCheckBox.setOnCheckedChangeListener { _, checked ->
            if (!updatingControls) viewModel.updateSelected { it.copy(shadow = checked) }
        }
        binding.toolsStyle.opacitySlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !updatingControls) {
                viewModel.updateSelected { it.copy(opacity = value) }
            }
        }
        binding.toolsStyle.letterSpacingSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !updatingControls) {
                viewModel.updateSelected { it.copy(letterSpacingEm = value) }
            }
        }
    }

    private fun setup3dControls() {
        binding.tools3d.rotationXSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !updatingControls) viewModel.updateSelected { it.copy(rotationX = value) }
        }
        binding.tools3d.rotationYSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !updatingControls) viewModel.updateSelected { it.copy(rotationY = value) }
        }
        binding.tools3d.rotationZSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !updatingControls) viewModel.updateSelected { it.copy(rotationZ = value) }
        }
        binding.tools3d.depthSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !updatingControls) viewModel.updateSelected { it.copy(depthPx = value) }
        }
        binding.tools3d.perspectiveSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser && !updatingControls) {
                viewModel.updateSelected { it.copy(perspectivePx = value) }
            }
        }
        binding.tools3d.reset3dButton.setOnClickListener {
            val unit = minOf(viewModel.imageWidth, viewModel.imageHeight).toFloat()
            if (unit > 0f) {
                viewModel.updateSelected {
                    it.copy(
                        rotationX = 0f,
                        rotationY = 0f,
                        rotationZ = 0f,
                        depthPx = 0f,
                        perspectivePx = unit
                    )
                }
            }
        }
    }

    private fun bindTextControls(layer: TextLayer, unit: Float) {
        if (binding.toolsText.contentInput.text?.toString() != layer.text) {
            binding.toolsText.contentInput.setText(layer.text)
            binding.toolsText.contentInput.setSelection(layer.text.length)
        }
        val fontPosition = FontCatalog.all.indexOfFirst { it.id == layer.fontFamily }
            .coerceAtLeast(0)
        if (binding.toolsText.fontSpinner.selectedItemPosition != fontPosition) {
            binding.toolsText.fontSpinner.setSelection(fontPosition)
        }
        binding.toolsText.textSizeSlider.setRangeSafely(1f, unit * 2f, layer.textSizePx)
        binding.toolsText.textSizeValue.text = binding.root.context.getString(
            R.string.tool_text_size_value,
            layer.textSizePx.asPixels()
        )
        binding.toolsText.alignmentGroup.check(
            when (layer.alignment) {
                LayerTextAlign.LEFT -> R.id.alignLeftButton
                LayerTextAlign.CENTER -> R.id.alignCenterButton
                LayerTextAlign.RIGHT -> R.id.alignRightButton
            }
        )
        binding.toolsText.boldCheckBox.isChecked = layer.bold
        binding.toolsText.italicCheckBox.isChecked = layer.italic
    }

    private fun bindStyleControls(layer: TextLayer) {
        binding.toolsStyle.colorTitle.text = binding.root.context.getString(R.string.text_color_title)
        binding.toolsStyle.outlineColorTitle.text =
            binding.root.context.getString(R.string.outline_color_title)
        binding.toolsStyle.colorLayout.error = null
        binding.toolsStyle.outlineColorLayout.error = null
        binding.toolsStyle.colorInput.setTextIfDifferent(layer.color.asHex())
        binding.toolsStyle.outlineColorInput.setTextIfDifferent(layer.outlineColor.asHex())
        binding.toolsStyle.colorPreview.background = colorSwatch(layer.color)
        binding.toolsStyle.outlineColorPreview.background = colorSwatch(layer.outlineColor)
        binding.toolsStyle.outlineCheckBox.isChecked = layer.outlineWidthPx > 0f
        binding.toolsStyle.outlineWidthSlider.setRangeSafely(
            0f,
            layer.textSizePx * 0.2f,
            layer.outlineWidthPx
        )
        binding.toolsStyle.outlineWidthSlider.isEnabled = layer.outlineWidthPx > 0f
        binding.toolsStyle.outlineWidthValue.text = binding.root.context.getString(
            R.string.tool_outline_width_value,
            layer.outlineWidthPx.asPixels()
        )
        binding.toolsStyle.shadowCheckBox.isChecked = layer.shadow
        binding.toolsStyle.opacitySlider.setValueSafely(layer.opacity)
        binding.toolsStyle.letterSpacingSlider.setValueSafely(layer.letterSpacingEm)
        binding.toolsStyle.opacityValue.text = binding.root.context.getString(
            R.string.tool_opacity_value,
            (layer.opacity * 100f).roundToInt()
        )
        binding.toolsStyle.letterSpacingValue.text = binding.root.context.getString(
            R.string.tool_letter_spacing_value,
            layer.letterSpacingEm
        )
        // Estado da máscara (nível projeto): reflete sem disparar loop.
        binding.toolsStyle.maskEffectCheckBox.isChecked =
            viewModel.state.value?.maskEffectEnabled == true
        binding.toolsStyle.maskBrushButton.isChecked = binding.editorView.maskBrushActive
        binding.toolsStyle.maskSizeValue.text = binding.root.context.getString(
            R.string.mask_size,
            binding.editorView.maskBrushRadiusPx.roundToInt()
        )
    }

    private fun bind3dControls(layer: TextLayer, unit: Float) {
        binding.tools3d.rotationXSlider.setValueSafely(layer.rotationX)
        binding.tools3d.rotationYSlider.setValueSafely(layer.rotationY)
        binding.tools3d.rotationZSlider.setValueSafely(layer.rotationZ)
        binding.tools3d.depthSlider.setRangeSafely(-unit, unit, layer.depthPx)
        binding.tools3d.perspectiveSlider.setRangeSafely(
            unit * 0.25f,
            unit * 4f,
            layer.perspectivePx
        )
        binding.tools3d.rotationXValue.text = layer.rotationX.asDegrees()
        binding.tools3d.rotationYValue.text = layer.rotationY.asDegrees()
        binding.tools3d.rotationZValue.text = layer.rotationZ.asDegrees()
        binding.tools3d.depthValue.text = layer.depthPx.asPixels()
        binding.tools3d.perspectiveValue.text = layer.perspectivePx.asPixels()
    }

    private fun selectedLayer(): TextLayer? {
        val state = viewModel.state.value ?: return null
        return state.layers.firstOrNull { it.id == state.selectedId }
    }

    private fun toggleEyedropper() {
        val state = viewModel.state.value ?: return
        if (!state.hasImage || state.selectedId == null) {
            com.google.android.material.snackbar.Snackbar.make(
                binding.root,
                R.string.eyedropper_missing_layer,
                com.google.android.material.snackbar.Snackbar.LENGTH_SHORT
            ).show()
            return
        }
        val turningOn = !binding.editorView.eyedropperActive
        binding.editorView.eyedropperActive = turningOn
        binding.toolsStyle.eyedropperButton.isChecked = turningOn
        if (turningOn) {
            // Modos de palco são exclusivos: desliga o pincel.
            binding.editorView.maskBrushActive = false
            binding.toolsStyle.maskBrushButton.isChecked = false
            com.google.android.material.snackbar.Snackbar.make(
                binding.root,
                R.string.eyedropper_hint,
                com.google.android.material.snackbar.Snackbar.LENGTH_LONG
            ).show()
        }
    }

    private fun toggleMaskBrush() {
        val state = viewModel.state.value ?: return
        if (!state.hasImage) {
            com.google.android.material.snackbar.Snackbar.make(
                binding.root,
                R.string.mask_no_image,
                com.google.android.material.snackbar.Snackbar.LENGTH_SHORT
            ).show()
            return
        }
        val mask = viewModel.ensureMask()
        if (mask == null) {
            com.google.android.material.snackbar.Snackbar.make(
                binding.root,
                R.string.mask_no_image,
                com.google.android.material.snackbar.Snackbar.LENGTH_SHORT
            ).show()
            return
        }
        val turningOn = !binding.editorView.maskBrushActive
        binding.editorView.maskBrushActive = turningOn
        binding.editorView.setMask(viewModel.mask, viewModel.maskEffectEnabled)
        binding.toolsStyle.maskBrushButton.isChecked = turningOn
        if (turningOn) {
            // Modos de palco são exclusivos: desliga o conta-gotas.
            binding.editorView.eyedropperActive = false
            binding.toolsStyle.eyedropperButton.isChecked = false
            com.google.android.material.snackbar.Snackbar.make(
                binding.root,
                R.string.mask_brush_hint,
                com.google.android.material.snackbar.Snackbar.LENGTH_LONG
            ).show()
        }
    }

    private fun colorSwatch(color: Int): GradientDrawable {
        val density = binding.root.resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = 10f * density
            setStroke((1f * density).roundToInt(), 0x66FFFFFF)
        }
    }

    private fun applyColor(value: String?, layout: TextInputLayout, update: (Int) -> Unit) {
        val color = try {
            Color.parseColor(value?.trim().orEmpty())
        } catch (_: IllegalArgumentException) {
            null
        }
        if (color == null) {
            layout.error = layout.context.getString(R.string.invalid_color)
        } else {
            layout.error = null
            update(color)
        }
    }

    private fun android.widget.TextView.setTextIfDifferent(value: String) {
        if (text.toString() != value) {
            setText(value)
            if (this is android.widget.EditText) setSelection(value.length)
        }
    }

    private fun Slider.setValueSafely(newValue: Float) {
        val clamped = newValue.coerceIn(valueFrom, valueTo)
        val stepped = if (stepSize > 0f) {
            valueFrom + round((clamped - valueFrom) / stepSize) * stepSize
        } else {
            clamped
        }
        if (abs(value - stepped) > 0.001f) value = stepped
    }

    private fun Slider.setRangeSafely(minimum: Float, maximum: Float, newValue: Float) {
        valueFrom = minOf(valueFrom, minimum)
        valueTo = maxOf(valueTo, maximum)
        value = newValue.coerceIn(minimum, maximum)
        valueFrom = minimum
        valueTo = maximum
    }

    private fun Float.asDegrees(): String = String.format(Locale.getDefault(), "%.0f°", this)

    private fun Float.asPixels(): String = String.format(Locale.getDefault(), "%.0f px", this)

    private fun Int.asHex(): String = String.format(Locale.US, "#%08X", this)
}
