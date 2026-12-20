/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filelist

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.media.MediaPlayer
import android.animation.ValueAnimator
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.commit
import androidx.fragment.app.commitNow
import androidx.lifecycle.Lifecycle
import com.google.android.material.color.MaterialColors
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.navigation.HiddenFolders
import me.zhanghai.android.files.util.valueCompat

class FileListActivity : AppActivity() {
    private lateinit var fragment: FileListFragment
    private lateinit var panels: Array<FileListFragment>
    private var activePanel = 0
    private var touchX = 0f
    private var touchY = 0f
    private var touchTime = 0L
    private var draggingPanel = false
    private var panelAnimator: ValueAnimator? = null
    private var dragOffset = 0f
    private var breadcrumbGesture = false
    private var drawerGesture = false
    private var panelCount = 2
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var indicator: PanelIndicator
    private val prepareSecondPanel = Runnable { ensureNextPanel() }
    fun isFirstPanelActive(): Boolean = activePanel == 0
    fun openInAdjacentPanel(path: Path) {
        val target = if (activePanel < panelCount - 1) activePanel + 1 else (activePanel - 1).coerceAtLeast(0)
        if (target == activePanel) {
            fragment.navigateTo(path)
            return
        }
        if (!panels[target].isAdded) {
            val panelIntent = Intent(intent).apply { extraPath = path }
            panels[target] = FileListFragment()
                .putArgs(FileListFragment.Args(panelIntent))
                .also {
                    it.setPanelActive(false)
                    it.prepareForPanelNavigation()
                }
            supportFragmentManager.commitNow {
                add(android.R.id.content, panels[target], "panel_$target")
                setMaxLifecycle(panels[target], Lifecycle.State.STARTED)
            }
        } else {
            panels[target].navigateTo(path)
            panels[target].prepareForPanelNavigation()
        }
        positionPanels()
        indicator.bringToFront()
    }
    private val audioBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { stopAudio() }
    }
    private var player: MediaPlayer? = null
    private var playerPath: Path? = null
    private var audioQueue: List<Path> = emptyList()
    private lateinit var playerBar: LinearLayout
    private lateinit var playerScrim: View
    private lateinit var playButton: ImageButton
    private lateinit var seekBar: PrecisionSeekBar
    private lateinit var elapsed: TextView
    private lateinit var duration: TextView
    private val hideIndicator = Runnable { indicator.visibility = View.GONE }
    private val updateProgress = object : Runnable {
        override fun run() {
            player?.let {
                if (it.isPlaying && !seekBar.isTrackingTouch) {
                    seekBar.progress = it.currentPosition
                    elapsed.text = formatTime(it.currentPosition)
                }
                if (it.isPlaying) handler.postDelayed(this, 250)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Calls ensureSubDecor().
        findViewById<View>(android.R.id.content)
        val content = findViewById<FrameLayout>(android.R.id.content)
        panelCount = Settings.PANEL_COUNT.valueCompat.toIntOrNull()?.coerceIn(1, 3) ?: 2
        onBackPressedDispatcher.addCallback(this, audioBackCallback)
        if (savedInstanceState == null) {
            val stored = getSharedPreferences("panel_folders", MODE_PRIVATE)
            panels = Array(panelCount) { index ->
                val panelIntent = Intent(intent)
                if (Settings.RESTORE_PANEL_FOLDERS.valueCompat) {
                    stored.getString("path_$index", null)?.let { uri ->
                        runCatching { java8.nio.file.Paths.get(java.net.URI.create(uri)) }
                            .getOrNull()?.let { panelIntent.extraPath = safePanelPath(it) }
                    }
                }
                FileListFragment().putArgs(FileListFragment.Args(panelIntent))
            }
            panels.forEachIndexed { index, panel -> panel.setPanelActive(index == 0) }
            supportFragmentManager.commit {
                add(android.R.id.content, panels[0], "panel_0")
            }
        } else {
            // FragmentManager restores every previously added panel, including panels that no
            // longer exist after the user reduces the configured count. Remove those views so
            // an orphaned panel cannot be drawn on top of the active ones.
            for (index in panelCount until 3) {
                supportFragmentManager.findFragmentByTag("panel_$index")?.let { stalePanel ->
                    supportFragmentManager.commitNow { remove(stalePanel) }
                }
            }
            panels = Array(panelCount) { index ->
                (supportFragmentManager.findFragmentByTag("panel_$index") as FileListFragment?)
                    ?: FileListFragment().putArgs(FileListFragment.Args(intent))
            }
            activePanel = savedInstanceState.getInt("active_panel").coerceIn(0, panelCount - 1)
        }
        panels.forEachIndexed { index, panel -> panel.setPanelActive(index == activePanel) }
        panels[activePanel].setPanelActive(true)
        fragment = panels[activePanel]
        createIndicator(content)
    }

    override fun onStart() {
        super.onStart()
        val requestedCount = Settings.PANEL_COUNT.valueCompat.toIntOrNull()?.coerceIn(1, 3) ?: 2
        if (requestedCount != panelCount) {
            savePanelFolders()
            recreate()
            return
        }
        supportFragmentManager.executePendingTransactions()
        fragment.activatePanel()
        positionPanels()
        indicator.bringToFront()
        if (this::playerBar.isInitialized) {
            playerScrim.bringToFront()
            playerBar.bringToFront()
        }
        if (activePanel < panelCount - 1 && !panels[activePanel + 1].isAdded) {
            android.view.Choreographer.getInstance().postFrameCallback {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    handler.post(prepareSecondPanel)
                }
            }
        }
    }

    override fun onStop() {
        handler.removeCallbacks(prepareSecondPanel)
        savePanelFolders()
        super.onStop()
    }

    private fun savePanelFolders() {
        if (Settings.RESTORE_PANEL_FOLDERS.valueCompat) {
            getSharedPreferences("panel_folders", MODE_PRIVATE).edit().apply {
                panels.forEachIndexed { index, panel ->
                    panel.currentPanelPathOrNull()?.let {
                        putString("path_$index", safePanelPath(it).toUri().toString())
                    }
                }
            }.apply()
        }
    }

    private fun safePanelPath(path: Path): Path =
        if (HiddenFolders.containsOrDescendant(path)) {
            java8.nio.file.Paths.get(Environment.getExternalStorageDirectory().absolutePath)
        } else path

    private fun ensureNextPanel() {
        val next = activePanel + 1
        if (next >= panelCount || panels[next].isAdded || supportFragmentManager.isStateSaved) return
        supportFragmentManager.commit {
            add(android.R.id.content, panels[next], "panel_$next")
            setMaxLifecycle(panels[next], Lifecycle.State.STARTED)
        }
        supportFragmentManager.executePendingTransactions()
        val width = panels[activePanel].view?.width ?: 0
        panels[next].view?.translationX = ((next - activePanel) * width).toFloat()
        indicator.bringToFront()
        if (this::playerBar.isInitialized) {
            playerScrim.bringToFront()
            playerBar.bringToFront()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("active_panel", activePanel)
        super.onSaveInstanceState(outState)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (this::playerBar.isInitialized && playerBar.visibility == View.VISIBLE) {
            return super.dispatchTouchEvent(event)
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            drawerGesture = fragment.isPanelDrawerVisible()
        }
        if (drawerGesture) {
            val handled = super.dispatchTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL) drawerGesture = false
            return handled
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Finish an in-flight settle before a new gesture can move the same panel views.
                panelAnimator?.end()
                touchX = event.x
                touchY = event.y
                touchTime = event.eventTime
                draggingPanel = false
                breadcrumbGesture = fragment.isTouchInBreadcrumb(event.rawX, event.rawY)
                if (breadcrumbGesture) fragment.setPanelDrawerGestureEnabled(false)
            }
            MotionEvent.ACTION_MOVE -> {
                if (breadcrumbGesture) return super.dispatchTouchEvent(event)
                val dx = event.x - touchX
                val dy = event.y - touchY
                if (!draggingPanel && kotlin.math.abs(dx) > 12 * resources.displayMetrics.density &&
                    kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.2f &&
                    ((dx < 0 && activePanel < panelCount - 1) || (dx > 0 && activePanel > 0))) {
                    if (dx < 0) ensureNextPanel()
                    if (panels[activePanel + if (dx < 0) 1 else -1].view == null) return super.dispatchTouchEvent(event)
                    draggingPanel = true
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    showIndicator()
                }
                if (draggingPanel) { movePanels(dx); return true }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (breadcrumbGesture) fragment.setPanelDrawerGestureEnabled(true)
                if (draggingPanel) {
                    val width = panels[activePanel].requireView().width.toFloat()
                    val speed = dragOffset / (event.eventTime - touchTime).coerceAtLeast(1)
                    val complete = event.actionMasked == MotionEvent.ACTION_UP &&
                        (kotlin.math.abs(dragOffset) > width * 0.25f ||
                            kotlin.math.abs(speed) > 0.7f)
                    settlePanels(complete)
                    draggingPanel = false
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun positionPanels() {
        val width = panels[activePanel].requireView().width.toFloat()
        if (width == 0f) {
            panels[activePanel].requireView().post { positionPanels() }
            return
        }
        panels[activePanel].requireView().translationX = 0f
        panels.forEachIndexed { index, panel ->
            if (index != activePanel) panel.view?.translationX = (index - activePanel) * width
        }
    }

    private fun movePanels(offset: Float) {
        val width = panels[activePanel].requireView().width.toFloat()
        dragOffset = offset.coerceIn(if (activePanel < panelCount - 1) -width else 0f,
            if (activePanel > 0) width else 0f)
        panels.forEachIndexed { index, panel ->
            panel.view?.translationX = (index - activePanel) * width + dragOffset
        }
        updateIndicator(kotlin.math.abs(dragOffset) / width.coerceAtLeast(1f))
    }

    private fun settlePanels(complete: Boolean) {
        val width = panels[activePanel].requireView().width.toFloat()
        val target = if (complete) (if (dragOffset < 0) -width else width) else 0f
        ValueAnimator.ofFloat(dragOffset, target).apply {
            duration = (420 * kotlin.math.abs(target - dragOffset) / width.coerceAtLeast(1f))
                .toLong().coerceIn(280, 460)
            interpolator = PathInterpolator(0.25f, 0.1f, 0.25f, 1f)
            addUpdateListener { movePanels(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (panelAnimator === animation) panelAnimator = null
                    if (complete) {
                        val old = activePanel
                        panels[old].closePanelDrawer()
                        activePanel = old + if (target < 0) 1 else -1
                        fragment = panels[activePanel]
                        fragment.closePanelDrawer()
                        panels[old].setPanelActive(false)
                        fragment.setPanelActive(true)
                        supportFragmentManager.commit {
                            setMaxLifecycle(panels[old], Lifecycle.State.STARTED)
                            setMaxLifecycle(panels[activePanel], Lifecycle.State.RESUMED)
                        }
                        supportFragmentManager.executePendingTransactions()
                        fragment.activatePanel()
                        if (activePanel < panelCount - 1) handler.post(prepareSecondPanel)
                    }
                    positionPanels()
                    handler.removeCallbacks(hideIndicator)
                    handler.postDelayed(hideIndicator, 1200)
                }
            })
            panelAnimator = this
            start()
        }
    }

    private fun showIndicator() {
        if (panelCount == 1 || fragment.isPanelDrawerVisible()) return
        updateIndicator(0f)
        indicator.visibility = View.VISIBLE
        handler.removeCallbacks(hideIndicator)
    }

    private fun updateIndicator(progress: Float) {
        indicator.position = activePanel + if (dragOffset < 0) progress else -progress
    }

    fun hidePanelIndicator() {
        handler.removeCallbacks(hideIndicator)
        indicator.visibility = View.GONE
    }

    private fun createIndicator(content: FrameLayout) {
        indicator = PanelIndicator(this).apply {
            visibility = View.GONE
            count = panelCount
        }
        content.addView(indicator, FrameLayout.LayoutParams(
            (34 * resources.displayMetrics.density).toInt(),
            (18 * resources.displayMetrics.density).toInt(),
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = (26 * resources.displayMetrics.density).toInt() })
    }

    private class PanelIndicator(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xffd8d8e4.toInt() }
        var count = 2
        var position = 0f
            set(value) { field = value; invalidate() }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val middle = width / 2f
            for (index in 0 until count) {
                val weight = (1f - kotlin.math.abs(index - position)).coerceIn(0f, 1f)
                paint.alpha = (155 + 100 * weight).toInt()
                canvas.drawCircle(
                    middle + (index - (count - 1) / 2f) * 14f * density,
                    height / 2f,
                    (2.7f + 1.3f * weight) * density,
                    paint
                )
            }
        }
    }

    private class PrecisionSeekBar(context: Context) : SeekBar(context) {
        var isTrackingTouch = false
            private set
        var onPreview: (Int) -> Unit = {}
        var onCommit: (Int) -> Unit = {}

        override fun performClick(): Boolean = super.performClick()

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!isEnabled) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    isTrackingTouch = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    previewAt(event.x)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!isTrackingTouch) return false
                    previewAt(event.x)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!isTrackingTouch) return false
                    previewAt(event.x)
                    isTrackingTouch = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    onCommit(progress)
                    performClick()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    isTrackingTouch = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        private fun previewAt(x: Float) {
            val trackWidth = (width - paddingLeft - paddingRight).coerceAtLeast(1)
            val fraction = ((x - paddingLeft) / trackWidth).coerceIn(0f, 1f)
            val position = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) 1f - fraction
                else fraction
            progress = (position * max).toInt()
            onPreview(progress)
        }
    }

    private fun createPlayer(content: FrameLayout) {
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val accent = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary,
            0xffaab2bd.toInt())
        val surface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface,
            0xff303034.toInt())
        val playerSurface = if (surface == Color.BLACK) {
            androidx.core.content.ContextCompat.getColor(this, R.color.color_surface_dark)
        } else surface
        val onSurface = MaterialColors.getColor(this,
            com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
        playerScrim = View(this).apply {
            setBackgroundColor(0x99000000.toInt())
            visibility = View.GONE
            setOnClickListener { stopAudio() }
        }
        content.addView(playerScrim, FrameLayout.LayoutParams(-1, -1))
        playerBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(20), dp(18), dp(20), dp(16))
            background = GradientDrawable().apply {
                setColor(playerSurface)
                cornerRadius = dp(28).toFloat()
            }
            elevation = dp(18).toFloat()
            isClickable = true
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val artwork = ImageView(this).apply {
            setImageResource(R.drawable.file_audio_icon)
            imageTintList = android.content.res.ColorStateList.valueOf(accent)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        header.addView(artwork, LinearLayout.LayoutParams(dp(36), dp(48)))
        val title = TextView(this).apply {
            setTextColor(onSurface)
            textSize = 17f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(7), 0, dp(4), 0)
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        playerBar.addView(header)
        val controls = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(16))
        }
        fun iconButton(icon: Int, description: String): ImageButton = ImageButton(this).apply {
            setImageResource(icon)
            imageTintList = android.content.res.ColorStateList.valueOf(onSurface)
            background = null
            contentDescription = description
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(13), dp(13), dp(13), dp(13))
        }
        val previous = iconButton(R.drawable.player_previous,
            getString(R.string.audio_player_previous))
        playButton = iconButton(R.drawable.player_pause, getString(R.string.audio_player_pause))
        playButton.background = GradientDrawable().apply {
            setColor(accent)
            shape = GradientDrawable.OVAL
        }
        playButton.imageTintList = android.content.res.ColorStateList.valueOf(playerSurface)
        playButton.translationX = dp(2).toFloat()
        playButton.setPadding(dp(14), dp(14), dp(14), dp(14))
        val next = iconButton(R.drawable.player_next, getString(R.string.audio_player_next))
        controls.addView(previous, LinearLayout.LayoutParams(dp(56), dp(56)))
        controls.addView(playButton, LinearLayout.LayoutParams(dp(64), dp(64)).apply {
            leftMargin = dp(20); rightMargin = dp(20)
        })
        controls.addView(next, LinearLayout.LayoutParams(dp(56), dp(56)))
        playerBar.addView(controls)
        seekBar = PrecisionSeekBar(this).apply {
            progressTintList = android.content.res.ColorStateList.valueOf(accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(accent)
            onPreview = { elapsed.text = formatTime(it) }
            onCommit = { player?.seekTo(it) }
        }
        playerBar.addView(seekBar, LinearLayout.LayoutParams(-1, dp(48)))
        val times = LinearLayout(this)
        elapsed = TextView(this).apply { text = "0:00"; setTextColor(onSurface) }
        duration = TextView(this).apply { setTextColor(onSurface) }
        times.addView(elapsed, LinearLayout.LayoutParams(0, -2, 1f))
        times.addView(duration)
        playerBar.addView(times)
        content.addView(playerBar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            val margin = dp(16)
            leftMargin = margin
            rightMargin = margin
            bottomMargin = dp(20)
        })
        playButton.setOnClickListener {
            player?.let { media ->
                if (media.isPlaying) {
                    media.pause()
                    handler.removeCallbacks(updateProgress)
                } else {
                    media.start()
                    handler.removeCallbacks(updateProgress)
                    handler.post(updateProgress)
                }
                updatePlayButton(media.isPlaying)
            }
        }
        previous.setOnClickListener { playAdjacentAudio(-1) }
        next.setOnClickListener { playAdjacentAudio(1) }
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) { player?.seekTo(progress); elapsed.text = formatTime(progress) }
            }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
        playerBar.tag = title
    }

    private fun updatePlayButton(playing: Boolean) {
        playButton.setImageResource(if (playing) R.drawable.player_pause else R.drawable.player_play)
        playButton.contentDescription = getString(if (playing) R.string.audio_player_pause
            else R.string.audio_player_play)
    }

    fun playAudio(path: Path) {
        audioBackCallback.remove()
        onBackPressedDispatcher.addCallback(this, audioBackCallback)
        if (!this::playerBar.isInitialized) {
            createPlayer(findViewById(android.R.id.content))
            playerScrim.bringToFront()
            playerBar.bringToFront()
        }
        if (path !in audioQueue) audioQueue = fragment.audioFiles()
        stopAudio()
        audioBackCallback.isEnabled = true
        try {
            val media = MediaPlayer()
            media.setDataSource(this, path.fileProviderUri)
            media.setOnPreparedListener {
                seekBar.max = it.duration
                duration.text = formatTime(it.duration)
                it.start()
                updatePlayButton(true)
                handler.post(updateProgress)
            }
            media.setOnCompletionListener {
                handler.removeCallbacks(updateProgress)
                updatePlayButton(false)
            }
            player = media
            playerPath = path
            (playerBar.tag as TextView).text = path.fileName.toString()
            playerScrim.visibility = View.VISIBLE
            playerBar.visibility = View.VISIBLE
            media.prepareAsync()
        } catch (exception: Exception) {
            stopAudio()
            android.widget.Toast.makeText(this, exception.localizedMessage, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun playAdjacentAudio(direction: Int) {
        val path = playerPath ?: return
        val files = audioQueue
        val index = files.indexOf(path)
        if (index >= 0 && files.isNotEmpty()) {
            playAudio(files[(index + direction + files.size) % files.size])
        }
    }

    private fun stopAudio() {
        audioBackCallback.isEnabled = false
        handler.removeCallbacks(updateProgress)
        player?.release()
        player = null
        playerPath = null
        playerScrim.visibility = View.GONE
        playerBar.visibility = View.GONE
    }

    private fun formatTime(milliseconds: Int): String {
        val seconds = milliseconds / 1000
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }

    override fun onDestroy() {
        if (this::playerBar.isInitialized) stopAudio()
        handler.removeCallbacks(hideIndicator)
        super.onDestroy()
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (fragment.onKeyShortcut(keyCode, event)) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    companion object {
        fun createViewIntent(path: Path): Intent =
            FileListActivity::class.createIntent()
                .setAction(Intent.ACTION_VIEW)
                .apply { extraPath = path }
    }

    class OpenFileContract : ActivityResultContract<List<MimeType>, Path?>() {
        override fun createIntent(context: Context, input: List<MimeType>): Intent =
            FileListActivity::class.createIntent()
                .setAction(Intent.ACTION_OPEN_DOCUMENT)
                .setType(MimeType.ANY.value)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_MIME_TYPES, input.map { it.value }.toTypedArray())

        override fun parseResult(resultCode: Int, intent: Intent?): Path? =
            if (resultCode == RESULT_OK) intent?.extraPath else null
    }

    class CreateFileContract : ActivityResultContract<Triple<MimeType, String?, Path?>, Path?>() {
        override fun createIntent(
            context: Context,
            input: Triple<MimeType, String?, Path?>
        ): Intent =
            FileListActivity::class.createIntent()
                .setAction(Intent.ACTION_CREATE_DOCUMENT)
                .setType(input.first.value)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .apply {
                    input.second?.let { putExtra(Intent.EXTRA_TITLE, it) }
                    input.third?.let { extraPath = it }
                }

        override fun parseResult(resultCode: Int, intent: Intent?): Path? =
            if (resultCode == RESULT_OK) intent?.extraPath else null
    }

    class OpenDirectoryContract : ActivityResultContract<Path?, Path?>() {
        override fun createIntent(context: Context, input: Path?): Intent =
            FileListActivity::class.createIntent()
                .setAction(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .apply { input?.let { extraPath = it } }

        override fun parseResult(resultCode: Int, intent: Intent?): Path? =
            if (resultCode == RESULT_OK) intent?.extraPath else null
    }
}
