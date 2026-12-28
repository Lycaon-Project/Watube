package com.watube.yard.ui.sheets

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.core.net.toUri
import androidx.core.text.bold
import androidx.core.text.buildSpannedString
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.setFragmentResult
import androidx.lifecycle.lifecycleScope
import com.watube.yard.R
import com.watube.yard.constants.IntentData
import com.watube.yard.databinding.ExternalLinkSheetBinding
import com.watube.yard.extensions.toastFromMainThread
import com.watube.yard.helpers.ClipboardHelper
import com.watube.yard.helpers.ContextHelper
import com.watube.yard.helpers.IntentHelper
import com.watube.yard.util.ExternalLink
import com.watube.yard.util.UnsafeSites
import kotlinx.coroutines.launch

// region Privacy
/**
 * Asked before a link of a description or a comment leaves the app: the real destination, in
 * plain ASCII and with the registered name set apart, whether the link is encrypted, whether
 * its name imitates another or is a site reported as dangerous, and the trackers taken out.
 * Opening is the caller's job, through [REQUEST_KEY], with the link cleaned of its trackers.
 */
class ExternalLinkSheet : ExpandedBottomSheet(R.layout.external_link_sheet) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = ExternalLinkSheetBinding.bind(view)
        val link = requireArguments().getString(IntentData.url)?.let(ExternalLink::parse)
        if (link == null) {
            dismiss()
            return
        }

        showDestination(binding, link)
        showNotes(binding, link)
        viewLifecycleOwner.lifecycleScope.launch {
            binding.linkUnsafe.isVisible = UnsafeSites.contains(requireContext().applicationContext, link.host)
        }
        binding.linkFull.text = link.url

        binding.linkOpen.setOnClickListener {
            // a double tap would open the link twice
            binding.linkOpen.isEnabled = false
            if (requireArguments().getBoolean(OPENS_ITSELF)) {
                open(link.url)
            } else {
                setFragmentResult(REQUEST_KEY, Bundle().apply { putString(IntentData.url, link.url) })
            }
            dismiss()
        }
        binding.linkCopy.setOnClickListener {
            // Android shows its own confirmation of the copy
            ClipboardHelper.save(requireContext(), getString(R.string.external_link_copy), link.url)
            dismiss()
        }
        binding.linkCancel.setOnClickListener { dismiss() }
    }

    private fun open(link: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, link.toUri()))
        } catch (_: Exception) {
            requireContext().toastFromMainThread(R.string.error)
        }
    }

    private fun showDestination(binding: ExternalLinkSheetBinding, link: ExternalLink) {
        val destination = binding.linkDestination
        val email = link.email
        if (email != null) {
            destination.text = email
            destination.contentDescription = getString(R.string.external_link_destination, email)
            return
        }
        // the whole name, all in one weight: without the public suffix list, setting a part
        // apart could stress a shared name (github.io) instead of its owner's
        destination.text = buildSpannedString { bold { append(link.host) } }
        destination.contentDescription = getString(R.string.external_link_destination, link.host)
    }

    private fun showNotes(binding: ExternalLinkSheetBinding, link: ExternalLink) {
        val web = link.email == null
        binding.linkSecure.isVisible = web && link.encrypted
        binding.linkUnencrypted.isVisible = web && !link.encrypted
        binding.linkLookalike.isVisible = link.lookalike
        if (link.lookalike) {
            binding.linkLookalike.text = getString(R.string.external_link_lookalike, link.unicodeHost)
        }
        val removed = link.removedParameters
        binding.linkTrackers.isVisible = removed.isNotEmpty()
        if (removed.isNotEmpty()) {
            binding.linkTrackers.text = resources.getQuantityString(
                R.plurals.external_link_trackers,
                removed.size,
                removed.size,
                removed.joinToString(", ")
            )
        }
    }

    companion object {
        const val REQUEST_KEY = "external_link_request"

        private const val OPENS_ITSELF = "opens_itself"

        fun newInstance(link: String) = ExternalLinkSheet().apply {
            arguments = Bundle().apply { putString(IntentData.url, link) }
        }

        /**
         * Asks before opening [link] from a view without a screen of its own to answer to. A link
         * whose real destination cannot be shown is not opened.
         */
        fun showFor(context: Context, link: String) {
            val activity = ContextHelper.tryUnwrapActivity<FragmentActivity>(context) ?: return
            if (!IntentHelper.isAllowedLink(link) || ExternalLink.parse(link) == null) {
                context.toastFromMainThread(R.string.error)
                return
            }
            ExternalLinkSheet().apply {
                arguments = Bundle().apply {
                    putString(IntentData.url, link)
                    putBoolean(OPENS_ITSELF, true)
                }
            }.show(activity.supportFragmentManager, null)
        }
    }
}
// endregion
