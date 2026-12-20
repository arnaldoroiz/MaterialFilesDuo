/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.settings

import android.os.Bundle
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import androidx.preference.PreferenceViewHolder
import android.widget.CompoundButton
import org.json.JSONObject
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.util.launchSafe
import me.zhanghai.android.files.compat.getDrawableCompat
import me.zhanghai.android.files.compat.setTintCompat
import me.zhanghai.android.files.navigation.StandardDirectoriesLiveData
import me.zhanghai.android.files.navigation.StandardDirectory
import me.zhanghai.android.files.ui.PreferenceFragmentCompat
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.valueCompat

class StandardDirectoryListPreferenceFragment : PreferenceFragmentCompat() {
    private var pendingDirectoryKey: String? = null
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingDirectoryKey = savedInstanceState?.getString("pending_directory_key")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pending_directory_key", pendingDirectoryKey)
        super.onSaveInstanceState(outState)
    }

    override fun onCreatePreferencesFix(
        savedInstanceState: Bundle?,
        rootKey: String?
    ) {}

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)

        StandardDirectoriesLiveData.observe(viewLifecycleOwner) { onStandardDirectoriesChanged(it) }
    }

    private fun onStandardDirectoriesChanged(
        standardDirectories: List<StandardDirectory>
    ) {
        var preferenceScreen = preferenceScreen
        val context = requireContext()
        val oldPreferences = mutableMapOf<String, Preference>()
        if (preferenceScreen == null) {
            preferenceScreen = preferenceManager.createPreferenceScreen(context)
            setPreferenceScreen(preferenceScreen)
        } else {
            for (index in preferenceScreen.preferenceCount - 1 downTo 0) {
                val preference = preferenceScreen.getPreference(index)
                preferenceScreen.removePreference(preference)
                oldPreferences[preference.key] = preference
            }
        }
        val secondaryTextColor = context.getColorByAttr(android.R.attr.textColorSecondary)
        for (standardDirectory in standardDirectories) {
            val key = standardDirectory.key
            var preference = oldPreferences[key] as SwitchPreferenceCompat?
            if (preference == null) {
                preference = object : SwitchPreferenceCompat(context) {
                    override fun onBindViewHolder(holder: PreferenceViewHolder) {
                        super.onBindViewHolder(holder)
                        // The themed preference widget disables direct clicks because ordinary
                        // switches toggle the whole preference row. Here the row opens the path.
                        (holder.findViewById(R.id.switchWidget) as? CompoundButton)?.apply {
                            isClickable = true
                            isFocusable = true
                        }
                        holder.itemView.setOnClickListener {
                            pendingDirectoryKey = key
                            val path = StandardDirectoriesLiveData.valueCompat
                                .first { it.key == key }.path
                            pathLauncher.launchSafe(path, this@StandardDirectoryListPreferenceFragment)
                        }
                    }
                }.apply {
                    this.key = key
                    isPersistent = false
                    onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, value ->
                        setEnabled(key, value as Boolean)
                        true
                    }
                }
            }
            preference.apply {
                icon = context.getDrawableCompat(standardDirectory.iconRes).apply {
                    mutate()
                    setTintCompat(secondaryTextColor)
                }
                title = standardDirectory.getTitle(context)
                summary = standardDirectory.path.toString()
                isChecked = standardDirectory.isEnabled
            }
            preferenceScreen.addPreference(preference)

        }
    }

    private fun setEnabled(id: String, isEnabled: Boolean) {
        val settingsList = Settings.STANDARD_DIRECTORY_SETTINGS.valueCompat.toMutableList()
        val index = settingsList.indexOfFirst { it.id == id }
        if (index != -1) {
            settingsList[index] = settingsList[index].copy(isEnabled = isEnabled)
        } else {
            val standardDirectory = StandardDirectoriesLiveData.valueCompat.find { it.key == id }!!
            settingsList += standardDirectory.toSettings().copy(isEnabled = isEnabled)
        }
        Settings.STANDARD_DIRECTORY_SETTINGS.putValue(settingsList)
    }
}
