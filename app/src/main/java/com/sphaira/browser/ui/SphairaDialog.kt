package com.sphaira.browser.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.sphaira.browser.R

/**
 * Native iOS Safari-style custom Alert & Bottom Action Sheet builder replacing 100% of
 * stock Android AlertDialogs across Sphaira with fluid animations & borderless hairlines.
 */
object SphairaDialog {

    data class InputField(
        val hint: String,
        val initialValue: String = "",
        val inputType: Int = InputType.TYPE_CLASS_TEXT,
        val multiLine: Boolean = false,
        val minLines: Int = 1,
        val maxLines: Int = 1,
    )

    data class ActionOption(
        val label: String,
        val destructive: Boolean = false,
        val accent: Boolean = false,
        val onClick: () -> Unit,
    )

    fun showConfirm(
        context: Context,
        title: String,
        message: String? = null,
        positiveLabel: String,
        negativeLabel: String = context.getString(R.string.cancel),
        destructive: Boolean = false,
        onConfirm: () -> Unit,
        onCancel: (() -> Unit)? = null,
    ): Dialog {
        val (dialog, card) = createAlertShell(context)
        val contentBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(context, 20), dp(context, 22), dp(context, 20), dp(context, 20))
        }

        contentBox.addView(
            TextView(context).apply {
                text = title
                setTextColor(ContextCompat.getColor(context, R.color.sph_text_primary))
                textSize = 17f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
            }
        )

        if (!message.isNullOrBlank()) {
            contentBox.addView(
                TextView(context).apply {
                    text = message
                    setTextColor(ContextCompat.getColor(context, R.color.sph_text_secondary))
                    textSize = 13.5f
                    gravity = Gravity.CENTER
                    setLineSpacing(dp(context, 2).toFloat(), 1f)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(context, 6) }
                }
            )
        }
        card.addView(contentBox)

        // Authentic iOS Alert Hairline Button Bar
        card.addView(makeHorizontalHairline(context))

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(context, 48),
            )
        }

        btnRow.addView(
            makeAlertAction(
                context = context,
                label = negativeLabel,
                textColor = ContextCompat.getColor(context, R.color.sph_ios_blue),
                bold = false,
            ) {
                dialog.dismiss()
                onCancel?.invoke()
            }
        )

        btnRow.addView(
            View(context).apply {
                setBackgroundColor(ContextCompat.getColor(context, R.color.sph_hairline))
                layoutParams = LinearLayout.LayoutParams(
                    maxOf(1, (0.5f * context.resources.displayMetrics.density).toInt()),
                    LinearLayout.LayoutParams.MATCH_PARENT,
                )
            }
        )

        btnRow.addView(
            makeAlertAction(
                context = context,
                label = positiveLabel,
                textColor = ContextCompat.getColor(
                    context,
                    if (destructive) R.color.sph_status_danger else R.color.sph_ios_blue,
                ),
                bold = true,
            ) {
                dialog.dismiss()
                onConfirm()
            }
        )

        card.addView(btnRow)
        dialog.show()
        return dialog
    }

    /**
     * Authentic iOS Bottom Action Sheet (grouped rounded actions + detached Cancel pill below).
     */
    fun showActionList(
        context: Context,
        title: String,
        subtitle: String? = null,
        options: List<ActionOption>,
    ): Dialog {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val sidePad = dp(context, 10)
        val botPad = dp(context, 10)
        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(sidePad, dp(context, 16), sidePad, botPad)
        }

        ViewCompat.setOnApplyWindowInsetsListener(outer) { v, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(sidePad + sys.left, dp(context, 16), sidePad + sys.right, botPad + sys.bottom)
            insets
        }

        val groupCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_ios_dialog_card)
            clipToOutline = true
        }

        // Subtle centered iOS Action Sheet Header
        val headerBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 13))
        }
        headerBox.addView(
            TextView(context).apply {
                text = title
                setTextColor(ContextCompat.getColor(context, R.color.sph_text_secondary))
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
        )
        if (!subtitle.isNullOrBlank()) {
            headerBox.addView(
                TextView(context).apply {
                    text = subtitle
                    setTextColor(ContextCompat.getColor(context, R.color.sph_text_muted))
                    textSize = 11.5f
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(context, 2) }
                }
            )
        }
        groupCard.addView(headerBox)

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val listBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val iosBlue = ContextCompat.getColor(context, R.color.sph_ios_blue)
        val dangerColor = ContextCompat.getColor(context, R.color.sph_status_danger)

        for (opt in options) {
            listBox.addView(makeHorizontalHairline(context))
            val row = TextView(context).apply {
                text = opt.label
                textSize = 17f
                setTypeface(null, if (opt.accent) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_ios_row_ripple)
                setTextColor(if (opt.destructive) dangerColor else iosBlue)
                setPadding(dp(context, 16), dp(context, 15), dp(context, 16), dp(context, 15))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                setOnClickListener {
                    dialog.dismiss()
                    opt.onClick()
                }
            }
            listBox.addView(row)
        }

        scroll.addView(listBox)
        groupCard.addView(scroll)
        outer.addView(groupCard)

        // Detached iOS Cancel Pill Card below
        val cancelCard = TextView(context).apply {
            text = context.getString(R.string.cancel)
            setTextColor(iosBlue)
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_ios_dialog_card)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(context, 54),
            ).apply { topMargin = dp(context, 8) }
            setOnClickListener { dialog.dismiss() }
        }
        IosMotion.attachPressScale(cancelCard, 0.98f)
        outer.addView(cancelCard)

        dialog.setContentView(outer)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.45f)
            setWindowAnimations(R.style.SphairaAnimActionSheet)
        }
        dialog.show()
        return dialog
    }

    fun showInputs(
        context: Context,
        title: String,
        fields: List<InputField>,
        positiveLabel: String = context.getString(R.string.save),
        negativeLabel: String = context.getString(R.string.cancel),
        onSubmit: (List<String>) -> Unit,
    ): Dialog {
        val (dialog, card) = createAlertShell(context)

        val contentBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 18), dp(context, 20), dp(context, 18), dp(context, 18))
        }

        contentBox.addView(
            TextView(context).apply {
                text = title
                setTextColor(ContextCompat.getColor(context, R.color.sph_text_primary))
                textSize = 17f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
        )

        val editTexts = mutableListOf<EditText>()
        for ((idx, field) in fields.withIndex()) {
            val et = EditText(context).apply {
                hint = field.hint
                setText(field.initialValue)
                setTextColor(ContextCompat.getColor(context, R.color.sph_text_primary))
                setHintTextColor(ContextCompat.getColor(context, R.color.sph_text_muted))
                textSize = if (field.multiLine) 12.5f else 14f
                setBackgroundResource(R.drawable.bg_pill)
                setPadding(
                    dp(context, 14),
                    dp(context, if (field.multiLine) 12 else 10),
                    dp(context, 14),
                    dp(context, if (field.multiLine) 12 else 10),
                )
                if (field.multiLine) {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    minLines = field.minLines
                    maxLines = field.maxLines
                    gravity = Gravity.TOP or Gravity.START
                    typeface = Typeface.MONOSPACE
                } else {
                    inputType = field.inputType
                    isSingleLine = true
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    if (field.multiLine) LinearLayout.LayoutParams.WRAP_CONTENT else dp(context, 44),
                ).apply {
                    topMargin = dp(context, if (idx == 0) 14 else 10)
                }
            }
            editTexts.add(et)
            contentBox.addView(et)
        }

        card.addView(contentBox)
        card.addView(makeHorizontalHairline(context))

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(context, 48),
            )
        }

        val iosBlue = ContextCompat.getColor(context, R.color.sph_ios_blue)
        btnRow.addView(
            makeAlertAction(context, negativeLabel, iosBlue, bold = false) {
                dialog.dismiss()
            }
        )
        btnRow.addView(
            View(context).apply {
                setBackgroundColor(ContextCompat.getColor(context, R.color.sph_hairline))
                layoutParams = LinearLayout.LayoutParams(
                    maxOf(1, (0.5f * context.resources.displayMetrics.density).toInt()),
                    LinearLayout.LayoutParams.MATCH_PARENT,
                )
            }
        )
        btnRow.addView(
            makeAlertAction(context, positiveLabel, iosBlue, bold = true) {
                val values = editTexts.map { it.text?.toString().orEmpty() }
                dialog.dismiss()
                onSubmit(values)
            }
        )

        card.addView(btnRow)
        @Suppress("DEPRECATION")
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.show()
        editTexts.firstOrNull()?.requestFocus()
        return dialog
    }

    private fun createAlertShell(context: Context): Pair<Dialog, LinearLayout> {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val outer = FrameLayout(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(dp(context, 32), dp(context, 24), dp(context, 32), dp(context, 24))
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_ios_dialog_card)
            clipToOutline = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        outer.addView(card)
        dialog.setContentView(outer)

        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
            setDimAmount(0.45f)
            setWindowAnimations(R.style.SphairaAnimAlert)
        }
        return dialog to card
    }

    private fun makeHorizontalHairline(context: Context): View = View(context).apply {
        setBackgroundColor(ContextCompat.getColor(context, R.color.sph_hairline))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            maxOf(1, (0.5f * context.resources.displayMetrics.density).toInt()),
        )
    }

    private fun makeAlertAction(
        context: Context,
        label: String,
        textColor: Int,
        bold: Boolean,
        onClick: () -> Unit,
    ): View = TextView(context).apply {
        text = label
        setTextColor(textColor)
        textSize = 16f
        setTypeface(null, if (bold) Typeface.BOLD else Typeface.NORMAL)
        gravity = Gravity.CENTER
        setBackgroundResource(R.drawable.bg_ios_row_ripple)
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        setOnClickListener { onClick() }
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
