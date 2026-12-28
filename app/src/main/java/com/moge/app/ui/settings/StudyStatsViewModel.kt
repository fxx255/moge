package com.moge.app.ui.settings

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moge.app.data.db.StudyStatsRepository
import com.moge.app.data.db.StudyPeriod
import com.moge.app.data.db.StudyStats
import com.moge.app.data.db.StudyWindow
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

internal data class StudyStatsState(
    val period: StudyPeriod,
    val stats: StudyStats? = null,
    val failed: Boolean = false,
)

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
internal class StudyStatsViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    repository: StudyStatsRepository,
) : ViewModel() {
    private val period = savedState.getStateFlow("studyPeriod", StudyPeriod.WEEK.name)
    private val refresh = MutableStateFlow(0)

    private fun selected(key: String) = StudyPeriod.entries.firstOrNull { it.name == key } ?: StudyPeriod.WEEK

    val state = combine(period, refresh) { key, _ -> selected(key) }
        .flatMapLatest { selected ->
            // Recompute calendar boundaries across midnight and daylight saving changes.
            flow {
                while (true) {
                    val now = Instant.now()
                    val zone = ZoneId.systemDefault()
                    val window = StudyWindow(selected, now.atZone(zone).toLocalDate(), zone)
                    emit(window)
                    delay((window.endMs - now.toEpochMilli()).coerceIn(1_000L, 900_000L))
                }
            }.distinctUntilChanged().flatMapLatest { window ->
                repository.observeStudyStats(window).map { StudyStatsState(selected, it) }
            }.onStart { emit(StudyStatsState(selected)) }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(StudyStatsState(selected, failed = true))
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StudyStatsState(selected(period.value)))

    fun select(value: StudyPeriod) { savedState["studyPeriod"] = value.name }
    fun retry() { refresh.value++ }
}
