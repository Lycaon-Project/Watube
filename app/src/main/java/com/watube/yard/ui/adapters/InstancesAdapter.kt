package com.watube.yard.ui.adapters

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.ListAdapter
import com.watube.yard.R
import com.watube.yard.api.obj.PipedInstance
import com.watube.yard.databinding.InstanceRowBinding
import com.watube.yard.ui.adapters.callbacks.DiffUtilItemCallback
import com.watube.yard.ui.viewholders.InstancesViewHolder
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// region Piped Instances
class InstancesAdapter(
    initialSelectionApiIndex: Int?,
    private val onSelectInstance: (index: Int) -> Unit
) : ListAdapter<PipedInstance, InstancesViewHolder>(
    DiffUtilItemCallback(areItemsTheSame = { oldItem, newItem ->
        oldItem.apiUrl == newItem.apiUrl
    })
) {
    private var selectedInstanceIndex = initialSelectionApiIndex?.takeIf { it >= 0 }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): InstancesViewHolder {
        val layoutInflater = LayoutInflater.from(parent.context)
        val binding = InstanceRowBinding.inflate(layoutInflater)
        return InstancesViewHolder(binding)
    }

    @SuppressLint("SetTextI18n")
    override fun onBindViewHolder(holder: InstancesViewHolder, position: Int) {
        val instance = getItem(holder.bindingAdapterPosition)

        holder.binding.apply {
            // a name is free text, a custom instance could take the one of another: the address
            // tells them apart
            val host = instance.apiUrl.toHttpUrlOrNull()?.host?.takeIf { it != instance.name }
            var instanceText = "${instance.name} ${instance.locations.ifEmpty { host?.let { "($it)" }.orEmpty() }}"
            if (instance.cdn) {
                instanceText += " (\uD83C\uDF10 CDN)"
            }
            if (instance.registrationDisabled) {
                instanceText +=
                    " (${root.context.getString(R.string.registration_disabled)})"
            }
            if (instance.uptimeMonth != null) {
                instanceText += ", " + root.context.getString(R.string.uptime, instance.uptimeMonth)
            }
            radioButton.text = instanceText

            radioButton.alpha = if (instance.isCurrentlyDown) 0.5f else 1f

            radioButton.setOnCheckedChangeListener(null)
            radioButton.isChecked = selectedInstanceIndex == position
            radioButton.setOnCheckedChangeListener { _, isChecked ->
                val oldIndex = selectedInstanceIndex
                selectedInstanceIndex = holder.absoluteAdapterPosition
                if (isChecked) onSelectInstance(position)
                oldIndex?.let { notifyItemChanged(oldIndex) }
                notifyItemChanged(position)
            }
        }
    }
}
// endregion
