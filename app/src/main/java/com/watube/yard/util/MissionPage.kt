package com.watube.yard.util

// region About
/** The bundled "Why Watube" page: an introduction, then sections started by an `<h2>`. */
data class MissionPage(val intro: String, val sections: List<Section>) {
    data class Section(val title: String, val body: String)

    companion object {
        private const val DEFAULT_LANGUAGE = "en"
        private val LANGUAGES = setOf(DEFAULT_LANGUAGE, "de", "es", "fr", "nl")

        fun fileFor(language: String) =
            "mission/mission_${language.takeIf { it in LANGUAGES } ?: DEFAULT_LANGUAGE}.html"

        fun parse(html: String): MissionPage {
            val parts = html.substringAfter("<body>").substringBefore("</body>").split("<h2>")
            return MissionPage(
                intro = parts.first(),
                sections = parts.drop(1).map {
                    Section(it.substringBefore("</h2>"), it.substringAfter("</h2>"))
                }
            )
        }
    }
}
// endregion
