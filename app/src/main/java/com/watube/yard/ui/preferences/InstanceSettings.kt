package com.watube.yard.ui.preferences

import android.view.LayoutInflater
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.watube.yard.R
import com.watube.yard.api.PipedMediaServiceRepository
import com.watube.yard.api.RetrofitInstance
import com.watube.yard.api.obj.PipedInstance
import com.watube.yard.constants.IntentData
import com.watube.yard.constants.PreferenceKeys
import com.watube.yard.databinding.SimpleOptionsRecyclerBinding
import com.watube.yard.helpers.PreferenceHelper
import com.watube.yard.helpers.ProxyHelper
import com.watube.yard.ui.adapters.InstancesAdapter
import com.watube.yard.ui.base.BasePreferenceFragment
import com.watube.yard.ui.dialogs.CreateCustomInstanceDialog
import com.watube.yard.ui.dialogs.CustomInstancesListDialog
import com.watube.yard.ui.dialogs.DeleteAccountDialog
import com.watube.yard.ui.dialogs.LoginDialog
import com.watube.yard.ui.dialogs.LogoutDialog
import com.watube.yard.ui.models.InstancesModel
import com.watube.yard.ui.base.SecureAlertDialogBuilder
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrl

// region Piped Instances
/**
 * Behaviour of the instance / authentication / account rows (R.xml.instance_settings), shared
 * with the screen that shows them: [PrivacySettings] merges that XML into its hub. It is no
 * screen of its own anymore.
 */
abstract class InstanceSettings : BasePreferenceFragment() {
    private val token get() = PreferenceHelper.getToken()
    private var instances = mutableListOf<PipedInstance>()
    private val customInstancesModel: InstancesModel by activityViewModels()

    /**
     * Binds the instance / authentication / account rows, dialogs included (see
     * [onDisplayPreferenceDialog]).
     */
    protected fun bindInstancePreferences() {
        val instancePref = findPreference<ListPreference>(PreferenceKeys.FETCH_INSTANCE)!!
        val authInstanceToggle = findPreference<SwitchPreferenceCompat>(
            PreferenceKeys.AUTH_INSTANCE_TOGGLE
        )!!
        val authInstance = findPreference<ListPreference>(PreferenceKeys.AUTH_INSTANCE)!!
        val instancePrefs = listOf(instancePref, authInstance)

        lifecycleScope.launch {
            customInstancesModel.customInstances.collect { updatedInstances ->
                instances =
                    updatedInstances.map { PipedInstance(it.name, it.apiUrl) }.toMutableList()
                // update the instances to also show custom ones
                initInstancesPref(instancePrefs)
            }
        }

        authInstanceToggle.setOnPreferenceChangeListener { _, _ ->
            RetrofitInstance.apiLazyMgr.reset()
            logoutAndUpdateUI()
            true
        }

        val customInstance = findPreference<Preference>(PreferenceKeys.CUSTOM_INSTANCE)
        customInstance?.setOnPreferenceClickListener {
            CustomInstancesListDialog()
                .show(childFragmentManager, CreateCustomInstanceDialog::class.java.name)
            true
        }

        val login = findPreference<Preference>(PreferenceKeys.LOGIN_REGISTER)
        val logout = findPreference<Preference>(PreferenceKeys.LOGOUT)
        val deleteAccount = findPreference<Preference>(PreferenceKeys.DELETE_ACCOUNT)

        login?.isVisible = token.isEmpty()
        logout?.isVisible = token.isNotEmpty()
        deleteAccount?.isEnabled = token.isNotEmpty()

        childFragmentManager.setFragmentResultListener(
            INSTANCE_DIALOG_REQUEST_KEY,
            this
        ) { _, resultBundle ->
            val isLoggedIn = resultBundle.getBoolean(IntentData.loginTask)
            val isLoggedOut = resultBundle.getBoolean(IntentData.logoutTask)
            if (isLoggedIn) {
                login?.isVisible = false
                logout?.isVisible = true
                deleteAccount?.isEnabled = true
            } else if (isLoggedOut) {
                logoutAndUpdateUI()
            }
        }

        login?.setOnPreferenceClickListener {
            LoginDialog().show(childFragmentManager, LoginDialog::class.java.name)
            true
        }

        logout?.setOnPreferenceClickListener {
            LogoutDialog().show(childFragmentManager, LogoutDialog::class.java.name)
            true
        }

        deleteAccount?.setOnPreferenceClickListener {
            DeleteAccountDialog()
                .show(childFragmentManager, DeleteAccountDialog::class.java.name)
            true
        }

        val fullLocalMode = findPreference<SwitchPreferenceCompat>(PreferenceKeys.FULL_LOCAL_MODE)!!
        val localReturnYouTubeDislike = findPreference<SwitchPreferenceCompat>(PreferenceKeys.LOCAL_RYD)!!
        localReturnYouTubeDislike.isEnabled = fullLocalMode.isChecked
        fullLocalMode.setOnPreferenceChangeListener { _, newValue ->
            localReturnYouTubeDislike.isEnabled = newValue == true

            // when the full local mode gets enabled, the fetch instance is no longer used and replaced
            // fully by local extraction. thus, the user has to be logged out from the fetch instance
            if (newValue == true && !authInstanceToggle.isChecked) logoutAndUpdateUI()
            // leaving the full local mode: the media proxy of the instance is needed at once
            // (posted, the new value is only saved once this listener returns)
            if (newValue == false) view?.post { ProxyHelper.refreshProxyUrl(force = true) }
            true
        }
    }

    private fun initInstancesPref(instancePrefs: List<ListPreference>) = runCatching {
        // add the currently used instances to the list if they're currently down / not part
        // of the public instances list
        for (apiUrl in listOf(PipedMediaServiceRepository.apiUrl, RetrofitInstance.authUrl)) {
            if (instances.none { it.apiUrl == apiUrl }) {
                val origin = apiUrl.toHttpUrl().host
                instances.add(PipedInstance(origin, apiUrl, isCurrentlyDown = true))
            }
        }

        instances.sortBy { it.name }

        // If any preference dialog is visible in this fragment, it's one of the instance selection
        // dialogs. In order to prevent UX issues, we don't update the instances list then.
        if (isDialogVisible) return@runCatching

        for (instancePref in instancePrefs) {
            // add custom instances to the list preference
            instancePref.entries = instances.map { it.name }.toTypedArray()
            instancePref.entryValues = instances.map { it.apiUrl }.toTypedArray()
            instancePref.summaryProvider =
                Preference.SummaryProvider<ListPreference> { preference ->
                    preference.entry
                }
        }
    }

    override fun onDisplayPreferenceDialog(preference: Preference) {
        if (preference.key in arrayOf(
                PreferenceKeys.FETCH_INSTANCE,
                PreferenceKeys.AUTH_INSTANCE
            )
        ) {
            showInstanceSelectionDialog(preference as ListPreference)
        } else {
            super.onDisplayPreferenceDialog(preference)
        }
    }

    private fun showInstanceSelectionDialog(preference: ListPreference) {
        var selectedInstance = preference.value
        val selectedIndex = instances.indexOfFirst { it.apiUrl == selectedInstance }

        val layoutInflater = LayoutInflater.from(context)
        val binding = SimpleOptionsRecyclerBinding.inflate(layoutInflater)
        binding.optionsRecycler.layoutManager = LinearLayoutManager(context)

        val instances = ImmutableList.copyOf(this.instances)
        binding.optionsRecycler.adapter = InstancesAdapter(selectedIndex) {
            selectedInstance = instances[it].apiUrl
        }.also { it.submitList(instances) }

        SecureAlertDialogBuilder(requireContext())
            .setTitle(preference.title)
            .setView(binding.root)
            .setNeutralButton(R.string.addInstance) { _, _ ->
                CreateCustomInstanceDialog().show(childFragmentManager, null)
            }
            .setPositiveButton(R.string.okay) { _, _ ->
                // only tear down the session when the instance really changed: validating
                // the dialog with the very same instance must not log the user out
                if (selectedInstance != preference.value) {
                    preference.value = selectedInstance
                    resetForNewInstance(preference.key)
                }
            }
            .show()
    }

    private fun logoutAndUpdateUI() {
        PreferenceHelper.clearSession()
        Toast.makeText(context, getString(R.string.loggedout), Toast.LENGTH_SHORT).show()
        findPreference<Preference>(PreferenceKeys.LOGIN_REGISTER)?.isVisible = true
        findPreference<Preference>(PreferenceKeys.LOGOUT)?.isVisible = false
        findPreference<Preference>(PreferenceKeys.DELETE_ACCOUNT)?.isEnabled = false
    }

    /** [changedKey]: the preference of the instance that changed. */
    private fun resetForNewInstance(changedKey: String) {
        val authInstanceToggle = findPreference<SwitchPreferenceCompat>(
            PreferenceKeys.AUTH_INSTANCE_TOGGLE
        )!!

        // the session belongs to the instance it was opened on, the separate one when enabled
        val sessionKey = if (authInstanceToggle.isChecked) {
            PreferenceKeys.AUTH_INSTANCE
        } else {
            PreferenceKeys.FETCH_INSTANCE
        }
        if (changedKey == sessionKey) logoutAndUpdateUI()
        // the proxy of the former instance is never used for this one: fetch its own now
        ProxyHelper.refreshProxyUrl(force = true)
        RetrofitInstance.apiLazyMgr.reset()
        ActivityCompat.recreate(requireActivity())
    }

    companion object {
        const val INSTANCE_DIALOG_REQUEST_KEY = "instance_dialog_request_key"
    }
}
// endregion
