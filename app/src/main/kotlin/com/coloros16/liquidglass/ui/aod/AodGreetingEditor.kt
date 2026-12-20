package com.coloros16.liquidglass.ui.aod

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import com.coloros16.liquidglass.R
import com.coloros16.liquidglass.engine.AodGreeting
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal fun editAodGreeting(context: Context, initial: String, confirm: (String) -> Unit) {
    val field = EditText(context).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        minLines = 2
        maxLines = 4
        hint = AodGreeting.DEFAULT
        setText(initial)
        selectAll()
    }
    val inset = (22f * context.resources.displayMetrics.density).toInt()
    val box = FrameLayout(context).apply {
        setPadding(inset, 0, inset, 0)
        addView(field)
    }
    val dialog = MaterialAlertDialogBuilder(context)
        .setTitle(R.string.aod_greeting_edit)
        .setMessage(context.getString(R.string.aod_greeting_limit, AodGreeting.MAX_LINE))
        .setView(box)
        .setNegativeButton(android.R.string.cancel, null)
        .setNeutralButton(R.string.aod_greeting_reset, null)
        .setPositiveButton(android.R.string.ok, null)
        .create()
    dialog.setOnShowListener {
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            field.setText(AodGreeting.DEFAULT)
            field.selectAll()
        }
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val value = AodGreeting.validate(field.text.toString())
            if (value == null) {
                field.error = context.getString(R.string.aod_greeting_limit, AodGreeting.MAX_LINE)
            } else {
                dialog.dismiss()
                confirm(value)
            }
        }
        field.requestFocus()
        field.post { field.context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            ?.showSoftInput(field, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT) }
    }
    dialog.show()
}
