package com.raihanx.myra.ui.contacts

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.raihanx.myra.JarvisApp
import com.raihanx.myra.data.contacts.PersonalContactEntity
import com.raihanx.myra.data.contacts.PersonalContactRepository
import com.raihanx.myra.databinding.ActivityPersonalContactsBinding
import com.raihanx.myra.databinding.DialogEditPersonalContactBinding
import com.raihanx.myra.databinding.ItemPersonalContactBinding
import com.raihanx.myra.util.ThemeManager
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Dedicated Liquid Glass management UI for MYRA Personal Contacts.
 * Created by Raihan Sir.
 */
class PersonalContactsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPersonalContactsBinding
    private val repo by lazy { JarvisApp.instance.personalContactRepository }
    private val phoneManager by lazy { JarvisApp.instance.phoneControlManager }
    private val whatsAppAssistant by lazy { JarvisApp.instance.whatsAppAssistant }

    private var allContacts: List<PersonalContactEntity> = emptyList()
    private var currentQuery: String = ""

    private val adapter = ContactsAdapter(
        onDetails = { showContactDetails(it) },
        onEdit = { showAddEditDialog(it) },
        onDelete = { confirmDelete(it) },
        onCall = { confirmPhoneCall(it) },
        onWhatsAppMsg = { showWhatsAppComposeDialog(it) },
        onWhatsAppCall = { showWhatsAppCallDialog(it) }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityPersonalContactsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemeManager.applyDynamicBackground(binding.root)

        binding.btnBackContacts.setOnClickListener { finish() }
        binding.btnAddPersonalContact.setOnClickListener { showAddEditDialog(null) }
        binding.btnEmptyAddContact.setOnClickListener { showAddEditDialog(null) }

        binding.rvPersonalContacts.layoutManager = LinearLayoutManager(this)
        binding.rvPersonalContacts.adapter = adapter

        binding.etSearchContacts.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuery = s?.toString().orEmpty()
                binding.tvClearSearchContacts.visibility =
                    if (currentQuery.isNotBlank()) View.VISIBLE else View.GONE
                applyFilter()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        binding.tvClearSearchContacts.setOnClickListener {
            binding.etSearchContacts.setText("")
        }

        lifecycleScope.launch {
            repo.observeAll().collectLatest { list ->
                allContacts = list
                binding.tvContactsCountSubtitle.text =
                    "${list.size} saved locally • Voice & WhatsApp Ready"
                applyFilter()
            }
        }
    }

    private fun applyFilter() {
        val q = currentQuery.trim().lowercase()
        val filtered = if (q.isBlank()) {
            allContacts
        } else {
            val normQ = PersonalContactRepository.normalizeIndicAndLatin(q)
            allContacts.filter { c ->
                c.name.lowercase().contains(q) ||
                    c.phoneNumber.lowercase().contains(q) ||
                    c.aliases.lowercase().contains(q) ||
                    c.notes.lowercase().contains(q) ||
                    PersonalContactRepository.normalizeIndicAndLatin(c.name).contains(normQ) ||
                    PersonalContactRepository.normalizeIndicAndLatin(c.aliases).contains(normQ)
            }
        }

        adapter.submitList(filtered)
        binding.layoutEmptyContacts.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        binding.rvPersonalContacts.visibility = if (filtered.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun showAddEditDialog(existing: PersonalContactEntity?) {
        val dialogBinding = DialogEditPersonalContactBinding.inflate(layoutInflater)
        if (existing != null) {
            dialogBinding.etContactName.setText(existing.name)
            dialogBinding.etContactPhone.setText(existing.phoneNumber)
            dialogBinding.etContactAliases.setText(existing.aliases)
            dialogBinding.etContactNotes.setText(existing.notes)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(if (existing == null) "Add Personal Contact" else "Edit Contact")
            .setView(dialogBinding.root)
            .setPositiveButton(if (existing == null) "Save" else "Update") { _, _ ->
                lifecycleScope.launch {
                    val result = repo.saveContact(
                        existingId = existing?.id,
                        rawName = dialogBinding.etContactName.text?.toString().orEmpty(),
                        rawPhone = dialogBinding.etContactPhone.text?.toString().orEmpty(),
                        rawAliases = dialogBinding.etContactAliases.text?.toString().orEmpty(),
                        rawNotes = dialogBinding.etContactNotes.text?.toString().orEmpty()
                    )
                    when (result) {
                        is PersonalContactRepository.SaveResult.Saved -> {
                            val label = if (result.updatedExisting) "Updated" else "Saved"
                            Toast.makeText(
                                this@PersonalContactsActivity,
                                "$label ${result.contact.name} cleanly.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        is PersonalContactRepository.SaveResult.ValidationError -> {
                            Toast.makeText(this@PersonalContactsActivity, result.reason, Toast.LENGTH_LONG).show()
                        }
                        is PersonalContactRepository.SaveResult.DuplicateConflict -> {
                            Toast.makeText(
                                this@PersonalContactsActivity,
                                "Phone number already saved under '${result.existing.name}'.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showContactDetails(contact: PersonalContactEntity) {
        val details = buildString {
            appendLine("Name: ${contact.name}")
            appendLine("Phone: ${contact.phoneNumber}")
            if (contact.aliases.isNotBlank()) appendLine("Aliases: ${contact.aliases}")
            if (contact.notes.isNotBlank()) appendLine("Notes: ${contact.notes}")
        }.trim()

        MaterialAlertDialogBuilder(this)
            .setTitle(contact.name)
            .setMessage(details)
            .setPositiveButton("Call") { _, _ -> confirmPhoneCall(contact) }
            .setNeutralButton("Edit") { _, _ -> showAddEditDialog(contact) }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun confirmDelete(contact: PersonalContactEntity) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Delete Contact")
            .setMessage("Delete ${contact.name} (${contact.phoneNumber}) from MYRA Personal Contacts?")
            .setPositiveButton("Delete") { _, _ ->
                lifecycleScope.launch {
                    repo.deleteContact(contact.id)
                    Toast.makeText(this@PersonalContactsActivity, "Deleted ${contact.name}.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmPhoneCall(contact: PersonalContactEntity) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Confirm Phone Call")
            .setMessage("Call ${contact.name} at ${contact.phoneNumber}?")
            .setPositiveButton("Call Now") { _, _ ->
                val reply = phoneManager.makePhoneCall(contact.phoneNumber, confirmed = true)
                Toast.makeText(this, reply, Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showWhatsAppComposeDialog(contact: PersonalContactEntity) {
        val input = EditText(this).apply {
            hint = "Optional message (leave empty to open chat)"
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("WhatsApp Message → ${contact.name}")
            .setMessage("Number: ${contact.phoneNumber}\nCompose below or open WhatsApp directly:")
            .setView(input)
            .setPositiveButton("Open WhatsApp") { _, _ ->
                val text = input.text?.toString().orEmpty().trim()
                val msg = whatsAppAssistant.openComposeChat(contact.name, text)
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showWhatsAppCallDialog(contact: PersonalContactEntity) {
        MaterialAlertDialogBuilder(this)
            .setTitle("WhatsApp Call → ${contact.name}")
            .setMessage("Choose WhatsApp call type for ${contact.phoneNumber}:")
            .setPositiveButton("Voice Call") { _, _ ->
                val msg = whatsAppAssistant.makeCall(contact.name, isVideo = false)
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
            .setNeutralButton("Video Call") { _, _ ->
                val msg = whatsAppAssistant.makeCall(contact.name, isVideo = true)
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private class ContactsAdapter(
        private val onDetails: (PersonalContactEntity) -> Unit,
        private val onEdit: (PersonalContactEntity) -> Unit,
        private val onDelete: (PersonalContactEntity) -> Unit,
        private val onCall: (PersonalContactEntity) -> Unit,
        private val onWhatsAppMsg: (PersonalContactEntity) -> Unit,
        private val onWhatsAppCall: (PersonalContactEntity) -> Unit
    ) : ListAdapter<PersonalContactEntity, ContactsAdapter.VH>(Diff) {

        object Diff : DiffUtil.ItemCallback<PersonalContactEntity>() {
            override fun areItemsTheSame(a: PersonalContactEntity, b: PersonalContactEntity) = a.id == b.id
            override fun areContentsTheSame(a: PersonalContactEntity, b: PersonalContactEntity) = a == b
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemPersonalContactBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return VH(b)
        }

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

        inner class VH(private val b: ItemPersonalContactBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: PersonalContactEntity) {
                b.tvContactInitial.text = item.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
                b.tvContactName.text = item.name
                b.tvContactPhone.text = item.phoneNumber
                if (item.aliases.isNotBlank()) {
                    b.tvContactAliases.visibility = View.VISIBLE
                    b.tvContactAliases.text = "Aliases: ${item.aliases}"
                } else {
                    b.tvContactAliases.visibility = View.GONE
                }
                if (item.notes.isNotBlank()) {
                    b.tvContactNotes.visibility = View.VISIBLE
                    b.tvContactNotes.text = item.notes
                } else {
                    b.tvContactNotes.visibility = View.GONE
                }
                b.root.setOnClickListener { onDetails(item) }
                b.btnEditContact.setOnClickListener { onEdit(item) }
                b.btnDeleteContact.setOnClickListener { onDelete(item) }
                b.btnCallContact.setOnClickListener { onCall(item) }
                b.btnWhatsAppMessage.setOnClickListener { onWhatsAppMsg(item) }
                b.btnWhatsAppCall.setOnClickListener { onWhatsAppCall(item) }
            }
        }
    }
}
