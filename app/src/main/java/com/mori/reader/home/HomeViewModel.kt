package com.mori.reader.home

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mori.reader.data.AppSettings
import com.mori.reader.data.DocumentWithState
import com.mori.reader.data.LibraryEntity
import com.mori.reader.library.LibraryRepository
import com.mori.reader.reading.LooseDocuments
import com.mori.reader.sync.SyncManager
import com.mori.reader.sync.SyncStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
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

/** 一个 WebDAV 书库的服务器信息和同步状态。 */
data class RemoteState(val url: String, val lastSyncAt: Long?, val status: SyncStatus)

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
    /** 以书库编号为键，本地书库没有。 */
    val remotes: Map<Long, RemoteState> = emptyMap(),
) {
    val remote = current?.let { remotes[it.id] }
    val recent = (documents + loose).filter { it.openedAt != null }.sortedByDescending { it.openedAt }.take(20)
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(private val repository: LibraryRepository, loose: LooseDocuments, private val sync: SyncManager, settings: Flow<AppSettings>) : ViewModel() {
    private class Local(val busy: Boolean = false, val problem: String? = null)

    private val expanded = MutableStateFlow<Map<Long, Set<String>>>(emptyMap())
    private val local = MutableStateFlow(Local())
    private val remotes = combine(sync.configs, sync.status) { configs, status ->
        configs.associate { it.libraryId to RemoteState(Uri.decode(it.url), it.lastSyncAt, status[it.libraryId] ?: SyncStatus()) }
    }
    private val currentId = repository.libraries.map { it.firstOrNull()?.id }.distinctUntilChanged()

    private val documents = currentId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.documents(id) }
        .combine(loose.documents) { inLibrary, loose -> inLibrary to loose }

    /** 首次读出数据之前为空，避免先闪一下空白页。 */
    val state = combine(repository.libraries, documents, expanded, local, remotes) { libraries, docs, open, local, remotes ->
        val current = libraries.firstOrNull()
        val checking = current?.let { remotes[it.id] }?.status?.let { it.running && it.total == null } == true
        HomeState(libraries, current, docs.first, docs.second, current?.let { open[it.id] }.orEmpty(), local.busy || checking, local.problem, remotes)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        // 换书库时刷新；改了要跳过的文件夹也要重新扫描。
        viewModelScope.launch {
            combine(currentId, settings.map { it.skipFolders }.distinctUntilChanged()) { id, _ -> id }.collect { if (it != null) refresh(it) }
        }
    }

    fun refresh() {
        state.value?.current?.id?.let(::refresh)
    }

    private fun refresh(id: Long) {
        viewModelScope.launch {
            if (repository.get(id)?.type == LibraryEntity.TYPE_WEBDAV) {
                local.value = Local()
                sync.sync(id)
                return@launch
            }
            local.value = Local(busy = true)
            try {
                repository.refresh(id)
                local.value = Local()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                local.value = Local(problem = e.message ?: "刷新失败")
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

    fun removeLibrary(library: LibraryEntity) {
        viewModelScope.launch { if (library.type == LibraryEntity.TYPE_WEBDAV) sync.remove(library) else repository.remove(library.id) }
    }

    fun confirmDeletes(accepted: Boolean) {
        state.value?.current?.id?.let { sync.confirmDeletes(it, accepted) }
    }
}
