package app.justread.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.justread.data.LibraryRepository
import app.justread.data.SourceChange
import app.justread.domain.ChangeSourceSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal data class ChangeRequest(
    val ids: List<String>, val sources: Set<String>, val options: ChangeSourceSettings,
    val single: Boolean, val keyword: String?,
)

/** One explicit preview can continue in the app. Only the open dialog may apply it. */
internal class SourceChangeSession(private val repository: LibraryRepository, private val scope: CoroutineScope) {
    var request by mutableStateOf<ChangeRequest?>(null)
        private set
    var preview by mutableStateOf<List<SourceChange>?>(null)
        private set

    /** 搜索中逐条到达的候选；查找完成时由 [preview] 取代。 */
    var partial by mutableStateOf<List<SourceChange>>(emptyList())
        private set
    var status by mutableStateOf("")
        private set
    var searching by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun start(input: ChangeRequest) {
        clear()
        request = input
        searching = true
        status = "正在查找…"
        job = scope.launch {
            try {
                repository.setChangeSettings(input.options)
                val result = repository.previewChanges(
                    input.ids, input.sources, input.options, input.single, input.keyword,
                    progress = { if (request === input) status = it },
                    onPreview = { update ->
                        if (request === input) {
                            partial = partial.filterNot { it.book.id == update.book.id } + update
                        }
                    },
                )
                if (request === input) {
                    preview = result
                    status = "查找完成"
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { if (request === input) status = failure.message ?: "查找失败。" }
            finally { if (request === input) searching = false }
        }
    }

    fun clear() {
        job?.cancel()
        job = null
        preview = null
        partial = emptyList()
        searching = false
        request = null
        status = ""
    }
}
