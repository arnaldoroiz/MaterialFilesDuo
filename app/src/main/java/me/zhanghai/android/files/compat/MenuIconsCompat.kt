/*
 * Copyright (c) 2026 tommahu and Claude
 * All Rights Reserved.
 */

package me.zhanghai.android.files.compat

import android.annotation.SuppressLint
import android.view.Menu
import androidx.appcompat.view.menu.MenuBuilder

/** Show the icons of overflow menu items, which AppCompat hides by default. */
@SuppressLint("RestrictedApi")
fun Menu.setOptionalIconsVisibleCompat() {
    (this as? MenuBuilder)?.setOptionalIconsVisible(true)
}
