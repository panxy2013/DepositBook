package com.pxy.depositbook.ui.screen.stats

import com.pxy.depositbook.util.I18n

import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pxy.depositbook.data.model.GroupStat
import com.pxy.depositbook.data.model.PeriodPoint
import com.pxy.depositbook.data.model.TrendPoint
import com.pxy.depositbook.data.repo.DepositRepository
import com.pxy.depositbook.di.AppViewModelFactory
import com.pxy.depositbook.ui.theme.Accent
import com.pxy.depositbook.ui.theme.ChartColors
import com.pxy.depositbook.util.FormatUtils
import com.pxy.depositbook.viewmodel.StatsViewModel
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun StatsScreen(
    repository: DepositRepository,
    onOpenBank: (String) -> Unit = {},
    onOpenCalendar: () -> Unit = {},
) {
    val vm: StatsViewModel = viewModel(factory = AppViewModelFactory.provide(repository))
    val state by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // 手工修改指定月份本金
    var editDialog by remember { mutableStateOf(false) }
    var editPoint by remember { mutableStateOf<TrendPoint?>(null) }
    var editText by remember { mutableStateOf("") }
    var editError by remember { mutableStateOf<String?>(null) }
    // 两个时间段对比
    var compareA by remember { mutableStateOf<String?>(null) }
    var compareB by remember { mutableStateOf<String?>(null) }
    var comparePick by remember { mutableStateOf<String?>(null) }

    // 可选月份（趋势 + 历史快照），倒序
    val editMonths = remember(state.monthTrend, state.history) {
        val trendMap = state.monthTrend.associateBy { it.ym }
        val historyLast = state.history.filter { it.day.length >= 7 }
            .groupBy { it.day.take(7) }
            .mapValues { (_, l) -> l.maxBy { it.day } }
        (trendMap.keys + historyLast.keys).filter { it.length == 7 }.distinct().sortedDescending().map { ym ->
            TrendPoint(
                monthLabel = trendMap[ym]?.monthLabel ?: ym,
                principal = historyLast[ym]?.totalPrincipal ?: trendMap[ym]?.principal ?: 0.0,
                interest = historyLast[ym]?.totalInterest ?: trendMap[ym]?.interest ?: 0.0,
                ym = ym,
            )
        }
    }
    val periodsDesc = state.periods.sortedByDescending { it.ym }
    val compareBPoint = periodsDesc.firstOrNull { it.ym == compareB } ?: periodsDesc.firstOrNull()
    val compareAPoint = periodsDesc.firstOrNull { it.ym == compareA }
        ?: periodsDesc.getOrNull(1) ?: compareBPoint

    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(I18n.s("统计分析", "Statistics"), style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        I18n.s("共 ${state.summary.activeCount} 笔在存 · 本金 ${FormatUtils.money(state.summary.totalPrincipal)}", "${state.summary.activeCount} active · principal ${FormatUtils.money(state.summary.totalPrincipal)}"),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { Log.d("DepositBook", "StatsScreen: click calendar"); onOpenCalendar() }) {
                    Icon(Icons.Outlined.CalendarMonth, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(I18n.s("日历", "Calendar"))
                }
            }
        }

        item {
            SummaryStrip(
                principal = state.summary.totalPrincipal,
                interest = state.summary.totalInterestEarned,
                valueNow = state.summary.totalValueNow,
            )
        }

        item {
            SectionCard(I18n.s("资产分布（按账户）", "Asset Mix (by account)")) {
                if (state.groups.isEmpty()) {
                    EmptyHint(I18n.s("暂无数据", "No data"))
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DonutChart(
                            groups = state.groups.take(7),
                            modifier = Modifier.size(130.dp).clickable { if (state.groups.isNotEmpty()) onOpenBank(state.groups.first().name) },
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.groups.take(7).forEachIndexed { i, g ->
                                LegendRow(ChartColors[i % ChartColors.size], g.name, g.ratio) { onOpenBank(g.name) }
                            }
                        }
                    }
                }
            }
        }

        item {
            var trendMode by remember { mutableStateOf("month") }
            var changeMode by remember { mutableStateOf(false) }
            SectionCard(I18n.s("本金趋势", "Principal Trend")) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = trendMode == "month",
                        onClick = { trendMode = "month" },
                        label = { Text(I18n.s("按月", "Monthly")) },
                    )
                    FilterChip(
                        selected = trendMode == "year",
                        onClick = { trendMode = "year" },
                        label = { Text(I18n.s("按年", "Yearly")) },
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !changeMode,
                        onClick = { changeMode = false },
                        label = { Text(I18n.s("累计金额", "Cumulative")) },
                    )
                    FilterChip(
                        selected = changeMode,
                        onClick = { changeMode = true },
                        label = {
                            Text(
                                if (trendMode == "month") I18n.s("月度变动", "Monthly change")
                                else I18n.s("年度变动", "Yearly change")
                            )
                        },
                    )
                }
                Spacer(Modifier.height(10.dp))
                val points = if (trendMode == "month") state.monthTrend else state.yearTrend
                if (points.isEmpty()) {
                    EmptyHint(I18n.s("暂无数据", "No data"))
                } else {
                    TrendChart(points, changeMode)
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = {
                        editPoint = null
                        editText = ""
                        editError = null
                        editDialog = true
                    }) {
                        Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(I18n.s("编辑历史本金（按月）", "Edit historical principal (monthly)"))
                    }
                }
            }
        }

        item {
            SectionCard(I18n.s("两个时间段对比", "Compare Periods")) {
                if (periodsDesc.isEmpty()) {
                    EmptyHint(I18n.s("暂无数据", "No data"))
                } else {
                    val a = compareAPoint
                    val b = compareBPoint
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PeriodPicker(
                            tag = "A",
                            point = a,
                            modifier = Modifier.weight(1f),
                            onClick = { comparePick = "A" },
                        )
                        PeriodPicker(
                            tag = "B",
                            point = b,
                            modifier = Modifier.weight(1f),
                            onClick = { comparePick = "B" },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    if (a != null && b != null) {
                        CompareMetric(I18n.s("本金变化", "Principal change"), a.principal, b.principal)
                        Spacer(Modifier.height(8.dp))
                        CompareMetric(I18n.s("预期收益变化", "Expected return change"), a.expectedInterest, b.expectedInterest)
                        Spacer(Modifier.height(8.dp))
                        CompareMetric(I18n.s("累计已获利息变化", "Earned interest change"), a.earnedInterest, b.earnedInterest)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            I18n.s(
                                "预期收益：定期存单按到期总利息，活期按一年年化估算；本金优先取当月快照。",
                                "Expected return: term deposits use interest at maturity; demand uses 1-year estimate. Principal comes from the month snapshot when available.",
                            ),
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item {
            SectionCard(I18n.s("历史资产记录（每日快照）", "Asset History (daily snapshots)")) {
                if (state.history.isEmpty()) {
                    EmptyHint(I18n.s("暂无记录，每天会自动记录一次", "No records yet; one snapshot is recorded daily"))
                } else {
                    // 按月归并：每月取最后一天的快照，倒序展示（全部历史月份）
                    val monthly = state.history
                        .groupBy { it.day.take(7) }
                        .map { (_, list) -> list.maxBy { it.day } }
                        .sortedByDescending { it.day }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        monthly.forEach { s ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    I18n.s("${s.day.take(4)}年${s.day.take(7).takeLast(2)}月", "${s.day.take(7)}"),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.width(78.dp),
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        I18n.s("本金 ${FormatUtils.moneyPlain(s.totalPrincipal)} · 本息 ${FormatUtils.moneyPlain(s.totalValue)}", "Principal ${FormatUtils.moneyPlain(s.totalPrincipal)} · P+I ${FormatUtils.moneyPlain(s.totalValue)}"),
                                        fontSize = 12.sp,
                                    )
                                    Text(
                                        I18n.s("已获利息 +${FormatUtils.moneyPlain(s.totalInterest)} · 在存 ${s.activeCount} 笔", "Interest +${FormatUtils.moneyPlain(s.totalInterest)} · ${s.activeCount} active") +
                                                if (s.manual) I18n.s(" · 手工修改", " · Edited") else "",
                                        fontSize = 10.sp,
                                        color = if (s.manual) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        val ym = s.day.take(7)
                                        editPoint = TrendPoint(
                                            monthLabel = I18n.s("${s.day.take(4)}年${s.day.take(7).takeLast(2)}月", ym),
                                            principal = s.totalPrincipal,
                                            interest = s.totalInterest,
                                            ym = ym,
                                        )
                                        editText = amountEditText(s.totalPrincipal)
                                        editError = null
                                        editDialog = true
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(I18n.s("编辑", "Edit"), fontSize = 12.sp)
                                }
                            }
                        }
                        Text(
                            I18n.s("快照为历史数据，之后删除/结清存单不会改变已有记录；清空所有数据才会删除", "Snapshots are immutable history: deleting or settling deposits won't change them; only Clear All Data removes them"),
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
        }

        item {
            SectionCard(I18n.s("账户明细（点击可查看明细）", "Account Details (tap to view)")) {
                if (state.groups.isEmpty()) {
                    EmptyHint(I18n.s("暂无数据", "No data"))
                } else {
                    state.groups.forEachIndexed { i, g ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onOpenBank(g.name) }
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // 银行图标（内置显示 logo，否则彩色首字圆标）+ 原配色小点
                            com.pxy.depositbook.ui.components.BankIcon(g.name, size = 22.dp)
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(ChartColors[i % ChartColors.size])
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(g.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                                Text(
                                    I18n.s("本金 ${FormatUtils.moneyPlain(g.principal)}", "Principal ${FormatUtils.moneyPlain(g.principal)}"),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("+" + FormatUtils.moneyPlain(g.interest), fontSize = 12.sp, color = Accent)
                                Text(
                                    FormatUtils.moneyPlain(g.valueNow),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowForward,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    // 手工修改指定月份本金：① 选择月份
    if (editDialog && editPoint == null) {
        AlertDialog(
            onDismissRequest = { editDialog = false },
            title = { Text(I18n.s("选择要修改本金的月份", "Select month to edit principal")) },
            text = {
                if (editMonths.isEmpty()) {
                    Text(I18n.s("暂无可编辑的月份", "No editable months yet"), fontSize = 13.sp)
                } else {
                    Column(
                        modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        editMonths.forEach { p ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        editPoint = p
                                        editText = amountEditText(p.principal)
                                        editError = null
                                    }
                                    .padding(vertical = 9.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.monthLabel, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    Text(
                                        I18n.s("${p.ym} · 当前本金 ${FormatUtils.moneyPlain(p.principal)}", "${p.ym} · principal ${FormatUtils.moneyPlain(p.principal)}"),
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    Icons.AutoMirrored.Outlined.ArrowForward,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editDialog = false; editPoint = null }) {
                    Text(I18n.s("取消", "Cancel"))
                }
            },
        )
    }

    // 手工修改指定月份本金：② 输入新金额
    val editing = editPoint
    if (editDialog && editing != null) {
        AlertDialog(
            onDismissRequest = { editPoint = null; editError = null },
            title = { Text(I18n.s("修改 ${editing.monthLabel} 本金", "Edit ${editing.monthLabel} principal")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        I18n.s(
                            "该月当前记录本金：${FormatUtils.moneyPlain(editing.principal)} 元",
                            "Recorded principal for this month: ${FormatUtils.moneyPlain(editing.principal)} CNY",
                        ),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = editText,
                        onValueChange = { v ->
                            editText = v.filter { c -> c.isDigit() || c == '.' }
                            editError = null
                        },
                        label = { Text(I18n.s("新本金金额（元）", "New principal (CNY)")) },
                        singleLine = true,
                        isError = editError != null,
                        supportingText = {
                            Text(
                                editError ?: I18n.s("仅用于该月记录，不影响存单本金", "Only updates this month's record, not deposit principal"),
                                fontSize = 10.sp,
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val v = editText.trim().toDoubleOrNull()
                    if (v == null || v < 0.0 || v.isNaN() || v.isInfinite()) {
                        editError = I18n.s("请输入有效的本金金额（≥ 0）", "Enter a valid principal (≥ 0)")
                    } else {
                        scope.launch {
                            val ok = repository.setMonthPrincipal(editing.ym, v)
                            if (ok) {
                                editDialog = false
                                editPoint = null
                                editError = null
                            } else {
                                editError = I18n.s("保存失败，请重试", "Save failed, please retry")
                            }
                        }
                    }
                }) {
                    Text(I18n.s("保存", "Save"))
                }
            },
            dismissButton = {
                TextButton(onClick = { editPoint = null; editError = null }) {
                    Text(I18n.s("返回选月", "Back"))
                }
            },
        )
    }

    // 对比时间段选择
    val pickTarget = comparePick
    if (pickTarget != null) {
        AlertDialog(
            onDismissRequest = { comparePick = null },
            title = {
                Text(
                    if (pickTarget == "A") I18n.s("选择对比时间段 A", "Select period A")
                    else I18n.s("选择对比时间段 B", "Select period B")
                )
            },
            text = {
                if (periodsDesc.isEmpty()) {
                    Text(I18n.s("暂无数据", "No data"), fontSize = 13.sp)
                } else {
                    Column(
                        modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        periodsDesc.forEach { p ->
                            val selected = if (pickTarget == "A") p.ym == compareAPoint?.ym else p.ym == compareBPoint?.ym
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        if (pickTarget == "A") compareA = p.ym else compareB = p.ym
                                        comparePick = null
                                    }
                                    .padding(vertical = 9.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        p.label,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        I18n.s(
                                            "本金 ${FormatUtils.moneyPlain(p.principal)} · 预期收益 ${FormatUtils.moneyPlain(p.expectedInterest)}",
                                            "Principal ${FormatUtils.moneyPlain(p.principal)} · Expected ${FormatUtils.moneyPlain(p.expectedInterest)}",
                                        ),
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (selected) {
                                    Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { comparePick = null }) {
                    Text(I18n.s("关闭", "Close"))
                }
            },
        )
    }
    }
}

/** 金额转纯数字编辑文本（保留到分，去掉无意义尾零） */
private fun amountEditText(v: Double): String {
    val r = kotlin.math.round(v * 100) / 100
    return if (r == r.toLong().toDouble()) r.toLong().toString()
    else "%.2f".format(r).trimEnd('0').trimEnd('.')
}

@Composable
private fun PeriodPicker(tag: String, point: PeriodPoint?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        Text(
            I18n.s("时间段 $tag", "Period $tag"),
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Text(point?.label ?: "-", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(2.dp))
        Text(
            if (point != null) I18n.s("本金 ${FormatUtils.moneyPlain(point.principal)}", "Principal ${FormatUtils.moneyPlain(point.principal)}") else "",
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun CompareMetric(label: String, a: Double, b: Double) {
    val diff = b - a
    val accent = com.pxy.depositbook.ui.theme.Accent
    val neg = MaterialTheme.colorScheme.error
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    val deltaText = when {
        kotlin.math.abs(diff) < 0.005 -> I18n.s("无变化", "No change")
        diff > 0 -> "+" + FormatUtils.moneyPlain(diff)
        else -> "-" + FormatUtils.moneyPlain(-diff)
    }
    val pctText = if (kotlin.math.abs(a) >= 0.005) {
        val pct = diff / a * 100.0
        " (" + (if (pct >= 0) "+" else "") + "%.1f%%".format(pct) + ")"
    } else ""
    Column(Modifier.fillMaxWidth()) {
        Text(label, fontSize = 11.sp, color = variant)
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                FormatUtils.moneyPlain(a) + " → " + FormatUtils.moneyPlain(b),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Text(
                deltaText + pctText,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (kotlin.math.abs(diff) < 0.005) variant else if (diff > 0) accent else neg,
            )
        }
    }
}

@Composable
private fun SummaryStrip(principal: Double, interest: Double, valueNow: Double) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp)) {
            StripItem(I18n.s("本金总额", "Total principal"), FormatUtils.moneyCompact(principal), Modifier.weight(1f))
            StripItem(I18n.s("累计利息", "Interest earned"), "+" + FormatUtils.moneyCompact(interest), Modifier.weight(1f), Accent)
            StripItem(I18n.s("本息合计", "P + I total"), FormatUtils.moneyCompact(valueNow), Modifier.weight(1f))
        }
    }
}

@Composable
private fun StripItem(label: String, value: String, modifier: Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    Column(modifier) {
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun DonutChart(groups: List<GroupStat>, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = 26.dp.toPx()
        val inset = stroke / 2
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(inset, inset)
        var start = -90f
        groups.forEachIndexed { i, g ->
            val sweep = g.ratio * 360f
            drawArc(
                color = ChartColors[i % ChartColors.size],
                startAngle = start,
                sweepAngle = sweep - 1.5f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke),
            )
            start += sweep
        }
    }
}

@Composable
private fun LegendRow(color: Color, name: String, ratio: Float, onClick: () -> Unit = {}) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(name, fontSize = 11.sp, maxLines = 1, modifier = Modifier.weight(1f))
        Text(
            "%.1f%%".format(ratio * 100),
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TrendChart(points: List<TrendPoint>, changeMode: Boolean) {
    val labelColor = MaterialTheme.colorScheme.onSurface
    val subtleColor = MaterialTheme.colorScheme.onSurfaceVariant
    val lineColor = MaterialTheme.colorScheme.primary
    val negColor = MaterialTheme.colorScheme.error
    val dotFill = MaterialTheme.colorScheme.surface
    val bubbleBg = MaterialTheme.colorScheme.inverseSurface
    val bubbleFg = MaterialTheme.colorScheme.inverseOnSurface

    var scrub by remember(points, changeMode) { mutableStateOf<Int?>(null) }
    val scrollState = rememberScrollState()

    // 变化量序列：首期取当期累计值（此前视作 0），之后为相邻两期之差
    val deltas = if (changeMode) {
        points.mapIndexed { i, p -> if (i == 0) p.total else p.total - points[i - 1].total }
    } else emptyList()
    val values = if (changeMode) deltas else points.map { it.total }

    fun valueText(v: Double): String =
        if (changeMode && v > 0) "+" + FormatUtils.moneyPlain(v) else FormatUtils.moneyPlain(v)

    // 纵轴自适应范围（左侧固定刻度与右侧滚动绘图区共用）
    val lo: Double
    val hi: Double
    if (changeMode) {
        val lowV = minOf(0.0, values.min())
        val highV = maxOf(0.0, values.max())
        val span = (highV - lowV).coerceAtLeast(maxOf(abs(highV), abs(lowV)) * 0.05).coerceAtLeast(1.0)
        lo = lowV - span * 0.18
        hi = highV + span * 0.18
    } else {
        val vMin = values.min()
        val vMax = values.max()
        val span = (vMax - vMin).coerceAtLeast(abs(vMax) * 0.04).coerceAtLeast(1.0)
        lo = vMin - span * 0.2
        hi = vMax + span * 0.2
    }
    val axisLabels = listOf(lo, (lo + hi) / 2, hi)

    val axisWidth = 62.dp
    val chartHeight = 220.dp
    val minStep = 62.dp

    // 展示全部历史；超出显示区域时横向滚动查看更早/更晚的周期
    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val plotViewport = (maxWidth - axisWidth).coerceAtLeast(1.dp)
            val plotWidth = maxOf(plotViewport, 24.dp + minStep * (points.size - 1).coerceAtLeast(0))
            val scrollable = plotWidth > plotViewport

            LaunchedEffect(points.size, changeMode) {
                // 默认定位到最新（最右侧），向左滑动查看历史
                snapshotFlow { scrollState.maxValue }.first { it > 0 }
                scrollState.scrollTo(scrollState.maxValue)
            }

            Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().height(chartHeight)) {
                // 固定左侧纵轴刻度（不随横向滚动移出视野）
                Canvas(Modifier.width(axisWidth).height(chartHeight)) {
                    val topPad = 24.dp.toPx()
                    val bottomLabels = 22.dp.toPx()
                    val plotTop = topPad
                    val plotBottom = size.height - bottomLabels
                    val plotH = (plotBottom - plotTop).coerceAtLeast(1f)
                    fun yOf(v: Double): Float = plotBottom - ((v - lo) / (hi - lo) * plotH).toFloat()
                    val axisPaint = android.graphics.Paint().apply {
                        isAntiAlias = true
                        textSize = 8.5.sp.toPx()
                        textAlign = android.graphics.Paint.Align.RIGHT
                        color = subtleColor.copy(alpha = 0.9f).toArgb()
                    }
                    axisLabels.forEach { v ->
                        val t = FormatUtils.moneyPlain(kotlin.math.round(v).toDouble())
                        val baseline = yOf(v) + axisPaint.textSize * 0.35f
                        drawIntoCanvas { it.nativeCanvas.drawText(t, size.width - 4.dp.toPx(), baseline, axisPaint) }
                    }
                }

                // 可横向滚动的绘图区
                Box(
                    Modifier
                        .weight(1f)
                        .height(chartHeight)
                        .horizontalScroll(scrollState),
                ) {
                    Canvas(
                        modifier = Modifier
                            .width(plotWidth)
                            .height(chartHeight),
                    ) {
                        val n = points.size
                        val textPaint = android.graphics.Paint().apply {
                            isAntiAlias = true
                            textSize = 9.5.sp.toPx()
                            textAlign = android.graphics.Paint.Align.CENTER
                            color = labelColor.toArgb()
                        }
                        val bubblePaint = android.graphics.Paint().apply {
                            isAntiAlias = true
                            textSize = 9.5.sp.toPx()
                            textAlign = android.graphics.Paint.Align.CENTER
                            color = bubbleFg.toArgb()
                        }

                        val plotLeft = 10.dp.toPx()
                        val plotRight = size.width - 10.dp.toPx()
                        val bottomLabels = 22.dp.toPx()
                        val topPad = 24.dp.toPx()
                        val plotTop = topPad
                        val plotBottom = size.height - bottomLabels
                        val plotH = (plotBottom - plotTop).coerceAtLeast(1f)
                        fun yOf(v: Double): Float = plotBottom - ((v - lo) / (hi - lo) * plotH).toFloat()

                        val stepX = if (n == 1) 0f else (plotRight - plotLeft) / (n - 1)
                        val cx = List(n) { i -> if (n == 1) (plotLeft + plotRight) / 2f else plotLeft + stepX * i }

                        // 网格线
                        val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
                        val gridColor = subtleColor.copy(alpha = 0.22f)
                        axisLabels.forEach { v ->
                            val y = yOf(v)
                            drawLine(gridColor, Offset(plotLeft, y), Offset(plotRight, y), strokeWidth = 1f, pathEffect = dash)
                        }

                        if (!changeMode) {
                            // 累计金额：面积渐变 + 折线
                            if (n >= 2) {
                                val fill = androidx.compose.ui.graphics.Path().apply {
                                    moveTo(cx[0], plotBottom)
                                    for (i in 0 until n) lineTo(cx[i], yOf(values[i]))
                                    lineTo(cx[n - 1], plotBottom)
                                    close()
                                }
                                drawPath(
                                    fill,
                                    androidx.compose.ui.graphics.Brush.verticalGradient(
                                        listOf(lineColor.copy(alpha = 0.18f), lineColor.copy(alpha = 0.01f)),
                                        startY = plotTop,
                                        endY = plotBottom,
                                    ),
                                )
                                val path = androidx.compose.ui.graphics.Path().apply {
                                    moveTo(cx[0], yOf(values[0]))
                                    for (i in 1 until n) lineTo(cx[i], yOf(values[i]))
                                }
                                drawPath(
                                    path = path,
                                    color = lineColor,
                                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                                )
                            }
                            for (i in 0 until n) {
                                val cy = yOf(values[i])
                                drawCircle(color = dotFill, radius = 5.5.dp.toPx(), center = Offset(cx[i], cy))
                                drawCircle(color = lineColor, radius = 4.dp.toPx(), center = Offset(cx[i], cy))
                            }
                        } else {
                            // 变动量：零轴 + 柱状图（存为正、取为负）
                            val zeroY = yOf(0.0)
                            drawLine(
                                subtleColor.copy(alpha = 0.45f),
                                Offset(plotLeft, zeroY),
                                Offset(plotRight, zeroY),
                                strokeWidth = 1.2.dp.toPx(),
                            )
                            val barW = min(if (n > 1) stepX * 0.55f else 18.dp.toPx(), 16.dp.toPx())
                            for (i in 0 until n) {
                                val v = values[i]
                                if (abs(v) < 1e-6) continue
                                val y = yOf(v)
                                val top = min(y, zeroY)
                                val h = abs(y - zeroY).coerceAtLeast(1.5.dp.toPx())
                                drawRoundRect(
                                    color = if (v >= 0) lineColor else negColor,
                                    topLeft = Offset(cx[i] - barW / 2, top),
                                    size = Size(barW, h),
                                    cornerRadius = CornerRadius(min(barW / 2, 3.dp.toPx())),
                                )
                            }
                        }

                        // 关键点标注：点数少时全标；点多时只标首尾、最高、最低与大幅变动点
                        val keyIndices: List<Int> = if (n <= 6) {
                            (0 until n).toList()
                        } else {
                            val s = sortedSetOf(0, n - 1, values.indices.maxBy { values[it] }, values.indices.minBy { values[it] })
                            val thr = (hi - lo) * 0.12
                            for (i in 1 until n) if (abs(values[i] - values[i - 1]) >= thr) s.add(i)
                            s.toList()
                        }
                        var lastText = ""
                        var lastRect: android.graphics.RectF? = null
                        for (i in keyIndices) {
                            val v = values[i]
                            val text = valueText(v)
                            val halfW = textPaint.measureText(text) / 2f
                            val labelX = cx[i].coerceIn(plotLeft + halfW + 2.dp.toPx(), size.width - halfW - 2.dp.toPx())
                            val labelY = if (!changeMode) {
                                (yOf(v) - 8.dp.toPx()).coerceAtLeast(textPaint.textSize)
                            } else if (v >= 0) {
                                (min(yOf(v), yOf(0.0)) - 6.dp.toPx()).coerceAtLeast(textPaint.textSize)
                            } else {
                                (yOf(v) + textPaint.textSize + 5.dp.toPx()).coerceAtMost(size.height - 2.dp.toPx())
                            }
                            val rect = android.graphics.RectF(
                                labelX - halfW,
                                labelY - textPaint.textSize,
                                labelX + halfW,
                                labelY + 2.dp.toPx(),
                            )
                            val prev = lastRect
                            if (text == lastText || (prev != null && android.graphics.RectF.intersects(prev, rect))) continue
                            drawIntoCanvas { it.nativeCanvas.drawText(text, labelX, labelY, textPaint) }
                            lastText = text
                            lastRect = rect
                        }

                        // 横轴标签：每点都有足够间距时全部显示
                        val labelEvery = if (stepX >= 44.dp.toPx()) 1 else kotlin.math.ceil(44.dp.toPx() / stepX).toInt().coerceAtLeast(1)
                        for (i in 0 until n step labelEvery) {
                            val text = points[i].monthLabel
                            val halfW = textPaint.measureText(text) / 2f
                            val x = cx[i].coerceIn(halfW + 2.dp.toPx(), size.width - halfW - 2.dp.toPx())
                            drawIntoCanvas { it.nativeCanvas.drawText(text, x, size.height - 6.dp.toPx(), textPaint) }
                        }

                        // 按住查看：竖线 + 气泡
                        scrub?.let { raw ->
                            val i = raw.coerceIn(0, n - 1)
                            val x = cx[i]
                            val dotY = yOf(values[i])
                            drawLine(
                                lineColor.copy(alpha = 0.35f),
                                Offset(x, plotTop),
                                Offset(x, plotBottom),
                                strokeWidth = 1.2.dp.toPx(),
                                pathEffect = dash,
                            )
                            drawCircle(color = lineColor, radius = 5.5.dp.toPx(), center = Offset(x, dotY))
                            val txt = points[i].monthLabel + "  " + valueText(values[i])
                            val pad = 8.dp.toPx()
                            val bw = bubblePaint.measureText(txt) + pad * 2
                            val bh = bubblePaint.textSize + pad
                            val bx = (x - bw / 2).coerceIn(2.dp.toPx(), size.width - bw - 2.dp.toPx())
                            val by = (dotY - bh - 12.dp.toPx()).coerceAtLeast(2.dp.toPx())
                            drawRoundRect(
                                color = bubbleBg,
                                topLeft = Offset(bx, by),
                                size = Size(bw, bh),
                                cornerRadius = CornerRadius(bh / 2),
                            )
                            drawIntoCanvas {
                                it.nativeCanvas.drawText(txt, bx + bw / 2, by + bh / 2 + bubblePaint.textSize * 0.35f, bubblePaint)
                            }
                        }
                    }
                }
            }

            if (scrollable) {
                Row(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.width(axisWidth))
                    TrendScrollbar(
                        scrollState = scrollState,
                        modifier = Modifier.weight(1f).padding(top = 2.dp),
                    )
                }
            }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            I18n.s("共 ${points.size} 期 · 默认显示最新，左右滑动或拖动滚动条查看全部历史", "${points.size} periods · newest shown first; swipe or drag the scrollbar to view all history"),
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 可拖动/点击的横向滚动条（仅内容超出显示区域时显示） */
@Composable
private fun TrendScrollbar(scrollState: androidx.compose.foundation.ScrollState, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f)
    val thumbColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(22.dp)
            .pointerInput(scrollState.maxValue) {
                detectDragGestures { change, drag ->
                    change.consume()
                    val max = scrollState.maxValue
                    if (max > 0) {
                        scope.launch {
                            scrollState.scrollTo((scrollState.value + drag.x).toInt().coerceIn(0, max))
                        }
                    }
                }
            },
    ) {
        val max = scrollState.maxValue
        if (max <= 0) return@Canvas
        val viewW = size.width
        val total = viewW + max
        val thumbW = (viewW * viewW / total).coerceAtLeast(28.dp.toPx()).coerceAtMost(viewW)
        val thumbX = (scrollState.value / max.toFloat()) * (viewW - thumbW)
        val cy = size.height / 2f
        val h = 5.dp.toPx()
        drawRoundRect(
            color = trackColor,
            topLeft = Offset(0f, cy - h / 2),
            size = Size(viewW, h),
            cornerRadius = CornerRadius(h / 2),
        )
        drawRoundRect(
            color = thumbColor,
            topLeft = Offset(thumbX, cy - h / 2),
            size = Size(thumbW, h),
            cornerRadius = CornerRadius(h / 2),
        )
    }
}

/** 手指 x 坐标 → 最近的数据点下标（左侧刻度栏之外的绘图区均匀分布） */
private fun nearestIndex(x: Float, leftPx: Float, width: Float, n: Int): Int {
    if (n <= 1) return 0
    val step = (width - leftPx) / (n - 1)
    return ((x - leftPx) / step).roundToInt().coerceIn(0, n - 1)
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
