package com.watube.yard.ui.activities

import android.os.Bundle
import android.text.method.LinkMovementMethod
import androidx.core.text.HtmlCompat
import androidx.core.text.parseAsHtml
import com.watube.yard.databinding.ActivityMissionBinding
import com.watube.yard.databinding.ItemMissionSectionBinding
import com.watube.yard.ui.base.BaseActivity
import com.watube.yard.ui.extensions.padBottomForSystemBars
import com.watube.yard.util.MissionPage

// region About
/**
 * "Why Watube": shows the local `mission/mission_<language>.html` page, in the language of the
 * app when it is translated, in English otherwise. The page is plain HTML drawn by text views,
 * one card per section: no WebView, no script.
 */
class MissionActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val binding = ActivityMissionBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padBottomForSystemBars()

        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        val file = MissionPage.fileFor(resources.configuration.locales[0].language)
        val page = MissionPage.parse(assets.open(file).bufferedReader().use { it.readText() })

        binding.missionIntro.text = render(page.intro)
        page.sections.forEach { section ->
            ItemMissionSectionBinding.inflate(layoutInflater, binding.missionSections, true).apply {
                sectionTitle.text = render(section.title)
                sectionBody.text = render(section.body)
                // the links leave the app through the system browser
                if ("<a " in section.body) {
                    sectionBody.movementMethod = LinkMovementMethod.getInstance()
                }
            }
        }
    }

    /** The parser ends every block with line breaks, which would leave a gap under the text. */
    private fun render(html: String) =
        html.parseAsHtml(HtmlCompat.FROM_HTML_SEPARATOR_LINE_BREAK_LIST_ITEM).trim()
}
// endregion
