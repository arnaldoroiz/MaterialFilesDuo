package me.zhanghai.android.files.navigation

import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat
import org.json.JSONObject

/** Built-in icons only. Names are stored instead of resource IDs, which may change between builds. */
object BookmarkIcons {
    val options = linkedMapOf(
        "directory" to R.drawable.directory_icon_white_24dp,
        "camera" to R.drawable.camera_icon_white_24dp,
        "image" to R.drawable.image_icon_white_24dp,
        "video" to R.drawable.video_icon_white_24dp,
        "audio" to R.drawable.audio_icon_white_24dp,
        "download" to R.drawable.download_icon_white_24dp,
        "document" to R.drawable.document_icon_white_24dp,
        "file" to R.drawable.file_icon_white_24dp,
        "alarm" to R.drawable.alarm_icon_white_24dp,
        "notification" to R.drawable.notification_icon_white_24dp,
        "podcast" to R.drawable.podcast_icon_white_24dp,
        "device" to R.drawable.device_icon_white_24dp,
        "sd_card" to R.drawable.sd_card_icon_white_24dp,
        "computer" to R.drawable.computer_icon_white_24dp,
        "shared_directory" to R.drawable.shared_directory_icon_white_24dp,
        "person" to R.drawable.person_icon_white_24dp,
        "lock" to R.drawable.lock_icon_white_24dp,
        "settings" to R.drawable.settings_icon_white_24dp,
        "about" to R.drawable.about_icon_white_24dp,
        "github" to R.drawable.github_icon_white_24dp
    )

    fun nameFor(id: Long): String =
        runCatching { JSONObject(Settings.BOOKMARK_ICONS.valueCompat).optString(id.toString()) }
            .getOrDefault("").ifEmpty { "directory" }

    fun iconFor(id: Long): Int = options[nameFor(id)] ?: R.drawable.directory_icon_white_24dp

    fun setIcon(id: Long, name: String) {
        val icons = runCatching { JSONObject(Settings.BOOKMARK_ICONS.valueCompat) }
            .getOrDefault(JSONObject())
        if (name == "directory") icons.remove(id.toString()) else icons.put(id.toString(), name)
        Settings.BOOKMARK_ICONS.putValue(icons.toString())
    }
}
