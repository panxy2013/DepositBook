package com.pxy.depositbook.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pxy.depositbook.data.entity.Deposit
import com.pxy.depositbook.data.model.DepositUi
import com.pxy.depositbook.data.model.StatsCalculator
import com.pxy.depositbook.data.model.SummaryStats
import com.pxy.depositbook.data.repo.DepositRepository
import com.pxy.depositbook.util.RemindConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val loading: Boolean = true,
    val summary: SummaryStats = SummaryStats(),
    val deposits: List<DepositUi> = emptyList(),
    val expiringSoon: List<DepositUi> = emptyList(),
)

class HomeViewModel(private val repo: DepositRepository) : ViewModel() {

    val state: StateFlow<HomeUiState> = repo.observeAll()
        .map { list ->
            val ui = StatsCalculator.toUiList(list)
            HomeUiState(
                loading = false,
                summary = StatsCalculator.summarize(list),
                deposits = ui.sortedWith(
                    // 总览：已到期存款置顶（越早到期越靠前），之后按剩余天数升序
                    compareBy<DepositUi> { !it.expired }
                        .thenBy { it.daysLeft }
                        .thenBy { it.deposit.id }
                ),
                expiringSoon = ui.filter { it.deposit.isActive && it.daysLeft in 0 until RemindConfig.days }
                    .sortedBy { it.daysLeft },
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeUiState())

    fun delete(deposit: Deposit) = viewModelScope.launch { repo.delete(deposit) }

    fun settle(deposit: Deposit) = viewModelScope.launch { repo.settle(deposit) }

    fun save(deposit: Deposit, onDone: (Long) -> Unit = {}) = viewModelScope.launch {
        val id = repo.save(deposit)
        onDone(id)
    }
}

class StatsViewModel(private val repo: DepositRepository) : ViewModel() {

    data class StatsUiState(
        val summary: SummaryStats = SummaryStats(),
        val groups: List<com.pxy.depositbook.data.model.GroupStat> = emptyList(),
        /** 按月趋势（最长 12 个月，从第一个非零月开始） */
        val monthTrend: List<com.pxy.depositbook.data.model.TrendPoint> = emptyList(),
        /** 按年趋势（最长 12 年，从第一个非零年开始） */
        val yearTrend: List<com.pxy.depositbook.data.model.TrendPoint> = emptyList(),
        /** 历史资产快照（按日期升序），删除存单不影响历史值 */
        val history: List<com.pxy.depositbook.data.entity.AssetSnapshot> = emptyList(),
        /** 可选月份指标（按年月升序），用于两个时间段对比 */
        val periods: List<com.pxy.depositbook.data.model.PeriodPoint> = emptyList(),
    )

    init {
        // 补记今天的快照（首次进入统计页时）
        viewModelScope.launch { runCatching { repo.recordTodaySnapshot() } }
    }

    val state: StateFlow<StatsUiState> = combine(
        repo.observeAll(),
        repo.observeSnapshots(),
    ) { list, history ->
        StatsUiState(
            summary = StatsCalculator.summarize(list),
            groups = StatsCalculator.groupByAccount(list),
            monthTrend = StatsCalculator.monthlyTrendEx(list, history),
            yearTrend = StatsCalculator.yearlyTrendEx(list, history),
            history = history,
            periods = StatsCalculator.periods(list, history),
        )
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StatsUiState())
}

class LogViewModel(private val repo: DepositRepository) : ViewModel() {

    val logs = repo.observeLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun addLog(action: String, content: String) = viewModelScope.launch {
        repo.addLog(action, content)
    }
}
