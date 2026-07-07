package moe.shizuku.manager.ktx

import android.text.Html
import android.text.Spanned
import androidx.core.text.HtmlCompat

fun CharSequence.toHtml(flags: Int = HtmlCompat.FROM_HTML_MODE_LEGACY): Spanned {
    return HtmlCompat.fromHtml(this.toString(), flags)
}

fun CharSequence.toHtml(tagHandler: Html.TagHandler): Spanned {
    return HtmlCompat.fromHtml(this.toString(), HtmlCompat.FROM_HTML_MODE_LEGACY, null, tagHandler)
}

fun CharSequence.toHtml(flags: Int, tagHandler: Html.TagHandler): Spanned {
    return HtmlCompat.fromHtml(this.toString(), flags, null, tagHandler)
}