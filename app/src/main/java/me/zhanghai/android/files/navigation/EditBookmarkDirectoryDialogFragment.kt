/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.navigation

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.view.WindowManager
import android.widget.GridLayout
import android.view.Gravity
import android.widget.ImageButton
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.EditBookmarkDirectoryDialogBinding
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.toUserFriendlyString
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.ParcelableParceler
import me.zhanghai.android.files.util.ParcelableState
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.finish
import me.zhanghai.android.files.util.getState
import me.zhanghai.android.files.util.launchSafe
import me.zhanghai.android.files.util.layoutInflater
import me.zhanghai.android.files.util.putState
import me.zhanghai.android.files.util.setTextWithSelection

class EditBookmarkDirectoryDialogFragment : AppCompatDialogFragment() {
    private val openPathLauncher =
        registerForActivityResult(FileListActivity.OpenDirectoryContract(), ::onOpenPathResult)

    private val args by args<Args>()

    private lateinit var path: Path
    private var iconName = "directory"

    private lateinit var binding: EditBookmarkDirectoryDialogBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        path = savedInstanceState?.getState<State>()?.path ?: args.bookmarkDirectory.path
        iconName = savedInstanceState?.getString("icon_name")
            ?: BookmarkIcons.nameFor(args.bookmarkDirectory.id)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        MaterialAlertDialogBuilder(requireContext(), theme)
            .setTitle(R.string.navigation_edit_bookmark_directory_title)
            .apply {
                binding = EditBookmarkDirectoryDialogBinding.inflate(context.layoutInflater)
                val bookmarkDirectory = args.bookmarkDirectory
                binding.nameLayout.placeholderText = bookmarkDirectory.defaultName
                if (savedInstanceState == null) {
                    binding.nameEdit.setTextWithSelection(bookmarkDirectory.name)
                }
                updatePathText()
                binding.pathText.setOnClickListener { onEditPath() }
                binding.iconButton.setOnClickListener { chooseIcon() }
                updateIcon()
                setView(binding.root)
            }
            .setPositiveButton(android.R.string.ok) { _, _ -> save() }
            .setNegativeButton(android.R.string.cancel) { dialog, _ -> dialog.cancel() }
            .setNeutralButton(R.string.remove) { _, _ -> remove() }
            .create()
            .apply {
                window!!.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
            }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        outState.putState(State(path))
        outState.putString("icon_name", iconName)
    }

    private fun onEditPath() {
        openPathLauncher.launchSafe(path, this)
    }

    private fun onOpenPathResult(result: Path?) {
        result ?: return
        path = result
        updatePathText()
    }

    private fun updatePathText() {
        binding.pathText.setText(path.toUserFriendlyString())
    }

    private fun updateIcon() {
        binding.iconButton.setImageResource(
            BookmarkIcons.options[iconName] ?: R.drawable.directory_icon_white_24dp)
    }

    private fun chooseIcon() {
        val context = requireContext()
        val size = (56 * resources.displayMetrics.density).toInt()
        val scroll = context.layoutInflater.inflate(R.layout.bookmark_icon_picker, null)
            as ScrollView
        val grid = scroll.findViewById<GridLayout>(R.id.iconGrid)
        val picker = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.navigation_bookmark_choose_icon)
            .setView(scroll)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        BookmarkIcons.options.entries.forEachIndexed { index, (name, iconRes) ->
            val button = ImageButton(context).apply {
                setImageResource(iconRes)
                imageTintList = binding.iconButton.imageTintList
                background = context.getDrawable(android.R.drawable.list_selector_background)
                contentDescription = name
                setOnClickListener {
                    iconName = name
                    updateIcon()
                    picker.dismiss()
                }
            }
            grid.addView(button, GridLayout.LayoutParams(
                GridLayout.spec(index / 5), GridLayout.spec(index % 5, 1f)
            ).apply {
                width = 0
                height = size
                setGravity(Gravity.FILL_HORIZONTAL or Gravity.CENTER_VERTICAL)
            })
        }
        picker.show()
    }

    private fun save() {
        val customName = binding.nameEdit.text.toString()
            .takeIf { it.isNotEmpty() && it != binding.nameLayout.placeholderText }
        val bookmarkDirectory = args.bookmarkDirectory.copy(customName = customName, path = path)
        BookmarkDirectories.replace(bookmarkDirectory)
        BookmarkIcons.setIcon(bookmarkDirectory.id, iconName)
        finish()
    }

    private fun remove() {
        BookmarkDirectories.remove(args.bookmarkDirectory)
        finish()
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)

        finish()
    }

    @Parcelize
    class Args(val bookmarkDirectory: BookmarkDirectory) : ParcelableArgs

    @Parcelize
    private class State(var path: @WriteWith<ParcelableParceler> Path) : ParcelableState
}
