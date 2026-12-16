package com.watube.yard.ui.views

import android.content.Context
import android.text.TextUtils
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.text.method.LinkMovementMethodCompat
import com.watube.yard.R
import com.watube.yard.helpers.ClipboardHelper
import com.watube.yard.ui.sheets.ExternalLinkSheet
import com.watube.yard.util.linkify

// region UI Components
class ExpandableTextView(context: Context, attributeSet: AttributeSet? = null) :
    AppCompatTextView(context, attributeSet) {

    init {
        maxLines = DEFAULT_MAX_LINES
        ellipsize = TextUtils.TruncateAt.END
        setBackgroundResource(R.drawable.rounded_ripple)
        movementMethod = LinkMovementMethodCompat.getInstance()

        setOnClickListener {
            maxLines = if (maxLines == DEFAULT_MAX_LINES) Int.MAX_VALUE else DEFAULT_MAX_LINES
        }
        setOnLongClickListener {
            ClipboardHelper.save(context, text = text.toString())
            true
        }
    }

    override fun setText(text: CharSequence?, type: BufferType?) {
        super.setText(text?.let { linkify(it) { link -> ExternalLinkSheet.showFor(context, link) } }, type)
    }

    companion object {
        private const val DEFAULT_MAX_LINES = 2
    }
}
// endregion
