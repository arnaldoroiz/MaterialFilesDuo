/*
 * Copyright (c) 2026 tommahu and Claude
 * All Rights Reserved.
 */

package me.zhanghai.android.files.trash

import android.os.Bundle
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import me.zhanghai.android.files.R
import me.zhanghai.android.files.compat.setOptionalIconsVisibleCompat
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.databinding.TrashActivityBinding
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.MimeTypeIcon
import me.zhanghai.android.files.file.guessFromExtension
import me.zhanghai.android.files.file.iconRes
import me.zhanghai.android.files.file.icon
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.util.showToast
import java.io.IOException
import java.text.DateFormat
import java.util.Date

/** What was moved to the trash, with the way back: restore, or delete for good. */
class TrashActivity : AppActivity() {
    private lateinit var binding: TrashActivityBinding
    private lateinit var adapter: Adapter
    private var menu: Menu? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = TrashActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        setTitle(R.string.trash_title)

        adapter = Adapter { updateMenu() }
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        Thread {
            val entries = Trash.entries()
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    adapter.submit(entries)
                    binding.emptyText.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
                    updateMenu()
                }
            }
        }.start()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.trash, menu)
        menu.setOptionalIconsVisibleCompat()
        this.menu = menu
        updateMenu()
        return true
    }

    private fun updateMenu() {
        val menu = menu ?: return
        val hasSelection = adapter.selected.isNotEmpty()
        menu.findItem(R.id.action_restore).isVisible = hasSelection
        menu.findItem(R.id.action_delete).isVisible = hasSelection
        menu.findItem(R.id.action_select_all).isEnabled = adapter.itemCount > 0
        menu.findItem(R.id.action_empty).isEnabled = adapter.itemCount > 0
        val count = adapter.selected.size
        supportActionBar?.title = if (count > 0) "$count" else getString(R.string.trash_title)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            R.id.action_restore -> {
                restore(adapter.selectedEntries())
                true
            }
            R.id.action_delete -> {
                confirmDelete(adapter.selectedEntries(), false)
                true
            }
            R.id.action_select_all -> {
                adapter.selectAll()
                true
            }
            R.id.action_empty -> {
                confirmDelete(adapter.allEntries(), true)
                true
            }
            else -> super.onOptionsItemSelected(item)
        }

    private fun restore(entries: List<Trash.Entry>) {
        Thread {
            var restored = 0
            var failure: String? = null
            for (entry in entries) {
                try {
                    Trash.restore(entry)
                    restored++
                } catch (e: IOException) {
                    e.printStackTrace()
                    if (failure == null) {
                        failure = e.message ?: entry.name
                    }
                }
            }
            runOnUiThread {
                if (restored > 0) {
                    showToast(getQuantityString(R.plurals.trash_restored_format, restored, restored))
                }
                failure?.let { showToast(getString(R.string.trash_restore_failed_format, it)) }
                adapter.selected.clear()
                load()
            }
        }.start()
    }

    private fun confirmDelete(entries: List<Trash.Entry>, all: Boolean) {
        if (entries.isEmpty()) {
            return
        }
        val message = if (all) {
            getString(R.string.trash_empty_confirm)
        } else {
            getQuantityString(R.plurals.trash_delete_confirm_format, entries.size, entries.size)
        }
        MaterialAlertDialogBuilder(this)
            .setMessage(message)
            .setPositiveButton(R.string.trash_action_delete) { _, _ ->
                // Keep metadata until the data is gone so failed deletions remain recoverable.
                FileJobService.delete(Trash.pathsToDelete(entries), this)
                adapter.selected.clear()
                adapter.submit(adapter.allEntries() - entries.toSet())
                binding.emptyText.visibility = if (adapter.itemCount == 0) View.VISIBLE else View.GONE
                updateMenu()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private class Adapter(private val onSelectionChanged: () -> Unit) :
        RecyclerView.Adapter<Adapter.ViewHolder>() {
        private var entries = emptyList<Trash.Entry>()
        val selected = mutableSetOf<String>()

        fun submit(entries: List<Trash.Entry>) {
            this.entries = entries
            selected.retainAll(entries.map { it.id }.toSet())
            notifyDataSetChanged()
        }

        fun allEntries(): List<Trash.Entry> = entries

        fun selectedEntries(): List<Trash.Entry> = entries.filter { it.id in selected }

        fun selectAll() {
            selected.addAll(entries.map { it.id })
            notifyDataSetChanged()
            onSelectionChanged()
        }

        override fun getItemCount(): Int = entries.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
            ViewHolder(
                LayoutInflater.from(parent.context).inflate(R.layout.trash_item, parent, false)
            )

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val entry = entries[position]
            val context = holder.itemView.context
            val iconRes = if (entry.isDirectory) {
                MimeTypeIcon.DIRECTORY.resourceId
            } else {
                MimeType.guessFromExtension(entry.name.substringAfterLast('.', "")).iconRes
            }
            holder.icon.setImageResource(iconRes)
            holder.title.text = entry.name
            val deleted = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(Date(entry.deletedAt))
            val size = if (entry.size >= 0) {
                " \u00b7 " + Formatter.formatShortFileSize(context, entry.size)
            } else {
                ""
            }
            holder.subtitle.text = context.getString(
                R.string.trash_item_summary_format, entry.originalPath.substringBeforeLast('/'),
                deleted + size
            )
            holder.checkBox.isChecked = entry.id in selected
            holder.itemView.setOnClickListener {
                if (!selected.remove(entry.id)) {
                    selected.add(entry.id)
                }
                holder.checkBox.isChecked = entry.id in selected
                onSelectionChanged()
            }
        }

        class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val icon: ImageView = itemView.findViewById(R.id.iconImage)
            val title: TextView = itemView.findViewById(R.id.titleText)
            val subtitle: TextView = itemView.findViewById(R.id.subtitleText)
            val checkBox: CheckBox = itemView.findViewById(R.id.checkBox)
        }
    }
}
