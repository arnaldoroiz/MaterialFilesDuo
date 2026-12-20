/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.settings

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONObject
import me.zhanghai.android.files.databinding.StandardDirectoryListFragmentBinding
import me.zhanghai.android.files.databinding.StandardDirectoryListItemBinding
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.navigation.StandardDirectoriesLiveData
import me.zhanghai.android.files.navigation.StandardDirectory
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.launchSafe
import me.zhanghai.android.files.util.valueCompat

class StandardDirectoryListFragment : Fragment() {
    private lateinit var binding: StandardDirectoryListFragmentBinding
    private val directoryAdapter = DirectoryAdapter()
    private var pendingDirectoryKey: String? = null
    private var dragging = false
    private var orderChanged = false

    private val pathLauncher = registerForActivityResult(
        FileListActivity.OpenDirectoryContract()
    ) { selected ->
        val key = pendingDirectoryKey ?: return@registerForActivityResult
        pendingDirectoryKey = null
        selected ?: return@registerForActivityResult
        val paths = runCatching { JSONObject(Settings.STANDARD_DIRECTORY_PATHS.valueCompat) }
            .getOrDefault(JSONObject())
        paths.put(key, selected.toUri().toString())
        Settings.STANDARD_DIRECTORY_PATHS.putValue(paths.toString())
    }

    private val touchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
        ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
    ) {
        override fun isLongPressDragEnabled() = false

        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder
        ): Boolean {
            val from = viewHolder.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (!directoryAdapter.move(from, to)) return false
            orderChanged = true
            return true
        }

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

        override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
            super.onSelectedChanged(viewHolder, actionState)
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                dragging = true
                orderChanged = false
            }
        }

        override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, viewHolder)
            if (dragging) {
                dragging = false
                if (orderChanged) {
                    Settings.STANDARD_DIRECTORY_ORDER.putValue(directoryAdapter.keys.joinToString("|"))
                }
                orderChanged = false
                directoryAdapter.update(StandardDirectoriesLiveData.valueCompat)
            }
        }
    })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingDirectoryKey = savedInstanceState?.getString("pending_directory_key")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pending_directory_key", pendingDirectoryKey)
        super.onSaveInstanceState(outState)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = StandardDirectoryListFragmentBinding.inflate(inflater, container, false)
        .also { binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val activity = requireActivity() as AppCompatActivity
        activity.setSupportActionBar(binding.toolbar)
        activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.adapter = directoryAdapter
        touchHelper.attachToRecyclerView(binding.recyclerView)
        StandardDirectoriesLiveData.observe(viewLifecycleOwner) {
            if (!dragging) directoryAdapter.update(it)
        }
    }

    private fun choosePath(directory: StandardDirectory) {
        pendingDirectoryKey = directory.key
        pathLauncher.launchSafe(directory.path, this)
    }

    private fun setEnabled(directory: StandardDirectory, enabled: Boolean) {
        val settings = Settings.STANDARD_DIRECTORY_SETTINGS.valueCompat.toMutableList()
        val index = settings.indexOfFirst { it.id == directory.key }
        if (index >= 0) {
            settings[index] = settings[index].copy(isEnabled = enabled)
        } else {
            settings += directory.toSettings().copy(isEnabled = enabled)
        }
        Settings.STANDARD_DIRECTORY_SETTINGS.putValue(settings)
    }

    private inner class DirectoryAdapter : RecyclerView.Adapter<DirectoryAdapter.Holder>() {
        private val items = mutableListOf<StandardDirectory>()
        val keys: List<String> get() = items.map { it.key }

        init { setHasStableIds(true) }

        override fun getItemId(position: Int) = items[position].key.hashCode().toLong()
        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder = Holder(
            StandardDirectoryListItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        )

        override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(items[position])

        fun move(from: Int, to: Int): Boolean {
            if (from !in items.indices || to !in items.indices || from == to) return false
            val item = items.removeAt(from)
            items.add(to, item)
            notifyItemMoved(from, to)
            return true
        }

        fun update(directories: List<StandardDirectory>) {
            if (keys != directories.map { it.key }) {
                items.clear()
                items.addAll(directories)
                notifyDataSetChanged()
                return
            }
            directories.forEachIndexed { index, directory ->
                if (items[index] != directory) {
                    items[index] = directory
                    notifyItemChanged(index)
                }
            }
        }

        inner class Holder(private val row: StandardDirectoryListItemBinding) :
            RecyclerView.ViewHolder(row.root) {
            fun bind(directory: StandardDirectory) {
                val tint = ColorStateList.valueOf(
                    requireContext().getColorByAttr(android.R.attr.textColorSecondary)
                )
                row.directoryIcon.setImageResource(directory.iconRes)
                row.directoryIcon.imageTintList = tint
                row.dragHandle.imageTintList = tint
                row.directoryTitle.text = directory.getTitle(requireContext())
                row.directoryPath.text = directory.path.toString()
                row.directorySwitch.setOnCheckedChangeListener(null)
                row.directorySwitch.isChecked = directory.isEnabled
                row.directorySwitch.setOnCheckedChangeListener { _, enabled ->
                    setEnabled(directory, enabled)
                }
                row.root.setOnClickListener { choosePath(directory) }
                row.dragHandle.setOnTouchListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        touchHelper.startDrag(this)
                        true
                    } else false
                }
            }
        }
    }
}
