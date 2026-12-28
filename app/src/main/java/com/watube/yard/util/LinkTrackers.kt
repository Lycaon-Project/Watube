package com.watube.yard.util

import org.schabi.newpipe.extractor.utils.PrivacyEvents
import java.util.Locale

// region Privacy
/**
 * Tracking parameters that the extractor (UrlPrivacy and its ClearURLs rules) leaves in links, from
 * "uBlock filters - Privacy" (uBlockOrigin/uAssets, GPL-3.0). They identify a click, a campaign or
 * a recipient on any site, and no page needs them.
 */
object LinkTrackers {
    private val PARAMETERS = setOf(
        "googsrc", "gad_source", "gad_campaignid", "fb_comment_id", "fbadid", "clckid", "ymclid",
        "ysclid", "ym_tracking_id", "hsa_acc", "hsa_ad", "hsa_cam", "hsa_grp", "hsa_kw", "hsa_la",
        "hsa_mt", "hsa_net", "hsa_ol", "hsa_src", "hsa_tgt", "hsa_ver", "hss_channel", "oft_id",
        "oft_k", "oft_lk", "oft_d", "oft_c", "oft_ck", "oft_ids", "oft_sk", "bsft_clkid",
        "bsft_eid", "bsft_mid", "bsft_uid", "bsft_aaid", "bsft_ek", "guce_referrer",
        "guce_referrer_sig", "pk_campaign", "pk_medium", "pk_source", "pk_cid", "vgo_ee",
        "cx_click", "cx_recsorder", "cx_recswidget", "gps_adid", "unicorn_click_id",
        "adjust_creative", "adjust_tracker_limit", "adjust_tracker", "adjust_adgroup",
        "adjust_campaign", "ir_campaignid", "ir_adid", "ir_partnerid", "at_campaign",
        "at_campaign_type", "at_creation", "at_emailtype", "at_link", "at_link_id",
        "at_link_origin", "at_link_type", "at_medium", "at_ptr_name", "at_recipient_id",
        "at_recipient_list", "at_send_date", "sfmc_id", "sfmc_activityid", "ss_email_id",
        "et_rid", "bbeml", "_branch_match_id", "_branch_referrer", "_bhlid", "sms_click",
        "sms_source", "sms_uph", "sc_customer", "sc_eh", "sc_uid", "adsterra_clid",
        "adsterra_placement_id", "igsh",
    )

    /** Archives and link checkers, whose address holds the whole address of another page. */
    private val HOLDS_ANOTHER_LINK = listOf(
        "web.archive.org", "wayback.archive-it.org", "archive.fo", "archive.is", "archive.li",
        "archive.md", "archive.ph", "archive.vn", "megalodon.jp", "urldefense.com",
    )

    /** [link], which leads to [host], without these parameters; the rest is left as it is. */
    fun remove(link: String, host: String): String {
        val beforeFragment = link.substringBefore('#')
        val query = beforeFragment.substringAfter('?', "")
        if (query.isEmpty() || HOLDS_ANOTHER_LINK.any { host == it || host.endsWith(".$it") }) return link

        val (trackers, kept) = query.split('&').partition {
            it.substringBefore('=').lowercase(Locale.ROOT) in PARAMETERS
        }
        if (trackers.isEmpty()) return link
        repeat(trackers.size) { PrivacyEvents.report(PrivacyEvents.Event.TRACKER_REMOVED) }
        return beforeFragment.substringBefore('?') +
            (if (kept.isEmpty()) "" else kept.joinToString("&", prefix = "?")) +
            link.substring(beforeFragment.length)
    }
}
// endregion
