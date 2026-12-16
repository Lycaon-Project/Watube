package com.watube.yard.util

import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ClickableSpan
import android.text.style.URLSpan
import android.text.util.Linkify
import android.view.View
import org.xml.sax.Attributes

// region Video Details
class LinkHandler(
    private val clickCallback: (String) -> Unit
) {
    private var linkTagStartIndex = -1
    private var link: String? = null

    fun handleTag(
        opening: Boolean,
        tag: String?,
        output: Editable?,
        attributes: Attributes?
    ): Boolean {
        // if the tag is not an anchor link, ignore for the default handler
        if (output == null || tag != "a") {
            return false
        }

        if (opening && attributes != null) {
            linkTagStartIndex = output.length
            link = attributes.getValue("href")
        } else if (!opening && linkTagStartIndex >= 0 && link != null) {
            setLinkSpans(output, linkTagStartIndex, output.length, link!!)
            linkTagStartIndex = -1
            link = null
        }
        return true
    }

    private fun setLinkSpans(output: Editable, start: Int, end: Int, link: String) {
        output.setSpan(
            CallbackLink(link, clickCallback),
            start,
            end,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }
}

private class CallbackLink(
    private val link: String,
    private val clickCallback: (String) -> Unit
) : ClickableSpan() {
    override fun onClick(widget: View) = clickCallback(link)

    override fun updateDrawState(ds: TextPaint) {
        super.updateDrawState(ds)
        ds.isUnderlineText = false
    }
}

/**
 * [text] with its plain web addresses made clickable through [clickCallback]. Android's own links
 * (autoLink) open the browser at once, without asking.
 */
fun linkify(text: CharSequence, clickCallback: (String) -> Unit): CharSequence {
    val linked = SpannableString(text)
    Linkify.addLinks(linked, Linkify.WEB_URLS)
    linked.getSpans(0, linked.length, URLSpan::class.java).forEach { span ->
        val start = linked.getSpanStart(span)
        val end = linked.getSpanEnd(span)
        linked.removeSpan(span)
        linked.setSpan(
            CallbackLink(span.url, clickCallback), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }
    return linked
}
// endregion
