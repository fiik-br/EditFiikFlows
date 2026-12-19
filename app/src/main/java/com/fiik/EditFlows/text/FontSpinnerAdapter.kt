package com.fiik.EditFlows.text

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.fiik.EditFlows.R

/**
 * Spinner cujo nome de cada fonte aparece desenhado com a própria fonte,
 * tanto no campo fechado quanto na lista aberta.
 */
class FontSpinnerAdapter(
    context: Context,
    private val options: List<FontOption>,
    private val typefaces: TypefaceProvider
) : ArrayAdapter<String>(
    context,
    R.layout.item_font_option,
    options.map { it.displayName }
) {
    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        return bindView(position, convertView, parent)
    }

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
        return bindView(position, convertView, parent)
    }

    private fun bindView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView as? TextView ?: LayoutInflater.from(context)
            .inflate(R.layout.item_font_option, parent, false) as TextView
        val option = options[position]
        view.text = option.displayName
        view.typeface = typefaces.typeface(option.id)
        view.setTextColor(ContextCompat.getColor(context, R.color.text_primary))
        return view
    }
}
