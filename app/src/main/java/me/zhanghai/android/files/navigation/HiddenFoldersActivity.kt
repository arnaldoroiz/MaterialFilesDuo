package me.zhanghai.android.files.navigation

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.databinding.TrashActivityBinding

class HiddenFoldersActivity : AppActivity() {
    private lateinit var binding: TrashActivityBinding
    private lateinit var adapter: FolderAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = TrashActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        supportActionBar!!.setTitle(R.string.hidden_folders_title)
        binding.emptyText.setText(R.string.hidden_folders_empty)
        adapter = FolderAdapter(
            onOpen = { path ->
                setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_PATH, path.toUri().toString()))
                finish()
            },
            onUnhide = { path ->
                if (!HiddenFolders.remove(path)) {
                    showToast(R.string.hidden_folder_media_marker_remove_failed)
                }
                load()
            }
        )
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        load()
        lifecycleScope.launch(Dispatchers.IO) { HiddenFolders.ensureMediaExcluded() }
    }

    private fun load() {
        val paths = HiddenFolders.all()
        adapter.paths = paths
        binding.emptyText.visibility = if (paths.isEmpty()) View.VISIBLE else View.GONE
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> { finish(); true }
        else -> super.onOptionsItemSelected(item)
    }

    companion object { const val EXTRA_PATH = "hidden_folder_path" }

    private class FolderAdapter(
        val onOpen: (Path) -> Unit,
        val onUnhide: (Path) -> Unit
    ) : RecyclerView.Adapter<FolderAdapter.Holder>() {
        var paths: List<Path> = emptyList()
            set(value) { field = value; notifyDataSetChanged() }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(android.view.LayoutInflater.from(parent.context)
                .inflate(R.layout.hidden_folder_item, parent, false))

        override fun getItemCount(): Int = paths.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val path = paths[position]
            holder.name.text = path.fileName?.toString() ?: path.toString()
            holder.path.text = path.toString()
            holder.itemView.setOnClickListener { onOpen(path) }
            holder.unhide.setOnClickListener { onUnhide(path) }
        }

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val name: TextView = view.findViewById(R.id.nameText)
            val path: TextView = view.findViewById(R.id.pathText)
            val unhide: ImageButton = view.findViewById(R.id.unhideButton)
        }
    }
}
