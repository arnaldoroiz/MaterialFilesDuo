package me.zhanghai.android.files.filelist

import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel

/** The pending copy or move belongs to the window, not to an individual panel. */
class SharedPasteViewModel : ViewModel() {
    val pasteStateLiveData = MutableLiveData(PasteState())

    val pasteState: PasteState
        get() = checkNotNull(pasteStateLiveData.value)

    fun addToPasteState(copy: Boolean, files: FileItemSet) {
        val state = pasteState
        var changed = false
        if (state.copy != copy) {
            changed = state.files.isNotEmpty()
            state.files.clear()
            state.copy = copy
        }
        changed = state.files.addAll(files) || changed
        if (changed) pasteStateLiveData.value = state
    }

    fun clearPasteState() {
        val state = pasteState
        if (state.files.isEmpty()) return
        state.files.clear()
        pasteStateLiveData.value = state
    }
}
