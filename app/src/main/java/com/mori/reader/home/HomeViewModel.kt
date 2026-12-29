package com.mori.reader.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mori.reader.data.DocumentWithState
import com.mori.reader.data.LibraryEntity
import com.mori.reader.library.LibraryRepository
import com.mori.reader.reading.LooseDocuments
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class HomeState(
    val libraries: List<LibraryEntity> = emptyList(),
    /** 最近打开的书库就是当前书库。 */
    val current: LibraryEntity? = null,
    val documents: List<DocumentWithState> = emptyList(),
    /** 从其他应用打开过的文稿。 */
    val loose: List<DocumentWithState> = emptyList(),
    val expanded: Set<String> = emptySet(),
    val refreshing: Boolean = false,
    val error: String? = null,
) {
    val recent = (documents + loose).filter { it.openedAt != null }.sortedByDescending { it.openedAt }.take(20)
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(private val repository: LibraryRepository, loose: LooseDocuments) : ViewModel() {
    private val expanded = MutableStateFlow<Map<Long, Set<String>>>(emptyMap())
    private val refreshing = MutableStateFlow(false)
    private val error = MutableStateFlow<String?>(null)
    private val currentId = repository.libraries.map { it.firstOrNull()?.id }.distinctUntilChanged()

    private val documents = currentId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.documents(id) }
        .combine(loose.documents) { inLibrary, loose -> inLibrary to loose }

    /** 首次读出数据之前为空，避免先闪一下空白页。 */
    val state = combine(repository.libraries, documents, expanded, refreshing, error) { libraries, docs, open, busy, problem ->
        val current = libraries.firstOrNull()
        HomeState(libraries, current, docs.first, docs.second, current?.let { open[it.id] }.orEmpty(), busy, problem)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch { currentId.collect { if (it != null) refresh(it) } }
    }

    fun refresh() {
        state.value?.current?.id?.let(::refresh)
    }

    private fun refresh(id: Long) {
        viewModelScope.launch {
            refreshing.value = true
            error.value = null
            try {
                repository.refresh(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error.value = e.message ?: "刷新失败"
            } finally {
                refreshing.value = false
            }
        }
    }

    fun toggle(folder: String) {
        val id = state.value?.current?.id ?: return
        expanded.update { all ->
            val open = all[id].orEmpty()
            all + (id to if (folder in open) open - folder else open + folder)
        }
    }

    fun addLibrary(folder: File) {
        viewModelScope.launch { repository.add(folder) }
    }

    fun openLibrary(id: Long) {
        viewModelScope.launch { repository.open(id) }
    }

    fun removeLibrary(id: Long) {
        viewModelScope.launch { repository.remove(id) }
    }
}
