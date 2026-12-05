package com.jimz011apps.hki7.ui

import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * A [StateFlow] derived from other state that does work only while someone collects it, and owns
 * no coroutine of its own.
 *
 * `stateIn(viewModelScope, WhileSubscribed(...))` looks like the same thing but is not: it starts a
 * sharing coroutine in the scope that lives as long as the scope does, whether anyone ever collects
 * again or not, and that coroutine keeps the last value alive. Selectors are created per page and
 * per widget, every time one enters composition — paging between views, scrolling a list, opening a
 * dialog — so each one left a coroutine and an old entity list behind in the ViewModel for the rest
 * of the session. Hours of use meant tens of thousands of them, and a heap that only grew.
 *
 * Here [value] is computed from the source on demand, and collecting just collects [updates]; when
 * the collector goes away, so does everything it started.
 *
 * [updates] must emit the current value first, as a StateFlow does; `combine`/`map` over StateFlows
 * do that already.
 */
@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
class DerivedStateFlow<T>(
    private val current: () -> T,
    private val updates: Flow<T>,
) : StateFlow<T> {
    override val value: T get() = current()
    override val replayCache: List<T> get() = listOf(value)

    override suspend fun collect(collector: FlowCollector<T>): Nothing {
        updates.distinctUntilChanged().collect(collector)
        awaitCancellation()
    }
}
