package com.pxy.depositbook.data.model

import com.pxy.depositbook.data.entity.AssetSnapshot
import com.pxy.depositbook.data.entity.Deposit
import com.pxy.depositbook.util.I18n
import com.pxy.depositbook.util.DateUtils
import com.pxy.depositbook.util.InterestCalculator
import java.time.LocalDate

/** 首页汇总统计 */
data class SummaryStats(
    val totalPrincipal: Double = 0.0,
    val todayInterest: Double = 0.0,
    val totalValueNow: Double = 0.0,
    val totalInterestEarned: Double = 0.0,
    val totalValueAtMaturity: Double = 0.0,
    val expiringSoonCount: Int = 0,
    val activeCount: Int = 0,
)

/** 按账户/银行分组的统计 */
data class GroupStat(
    val name: String,
    val principal: Double,
    val interest: Double,
    val valueNow: Double,
    val ratio: Float = 0f,
)

/** 月度趋势点 */
data class TrendPoint(
    val monthLabel: String,
    val principal: Double,
    val interest: Double,
    /** 对应年月（yyyy-MM），用于手工修改指定月份的本金 */
    val ym: String = "",
) {
    val total: Double = principal + interest
}

/** 单条存款的展示模型 */
data class DepositUi(
    val deposit: Deposit,
    val daysPassed: Long,
    val daysLeft: Long,
    val dailyInterest: Double,
    val interestEarned: Double,
    val valueNow: Double,
    val valueAtMaturity: Double,
    val progress: Float,
) {
    val expiringSoon: Boolean get() = !isDemand && daysLeft in 0 until com.pxy.depositbook.util.RemindConfig.days
    val urgent: Boolean get() = !isDemand && daysLeft in 0..7
    val expired: Boolean get() = !isDemand && daysLeft < 0
    /** 活期：按天计息、永不到期 */
    val isDemand: Boolean get() = InterestCalculator.isDemand(deposit)
}

/** 某个月份的资产/收益指标（用于两个时间段对比） */
data class PeriodPoint(
    /** yyyy-MM */
    val ym: String,
    val label: String,
    val principal: Double,
    /** 累计已获利息 */
    val earnedInterest: Double,
    /** 预期收益：定期=持有存单到期总利息；活期=年化预期利息（按 1 年估算） */
    val expectedInterest: Double,
    val activeCount: Int,
)

/** 时间段（起止月份，yyyy-MM） */
data class PeriodRange(
    val startYm: String,
    val endYm: String,
)

/** 某个时间段范围内的资产变化（期初 → 期末） */
data class PeriodRangeStat(
    val start: PeriodPoint,
    val end: PeriodPoint,
) {
    val principalChange: Double get() = end.principal - start.principal
    val expectedInterestChange: Double get() = end.expectedInterest - start.expectedInterest
    val earnedInterestChange: Double get() = end.earnedInterest - start.earnedInterest
    val label: String
        get() = if (start.ym == end.ym) start.label else "${start.label} ~ ${end.label}"
}

object StatsCalculator {

    fun summarize(deposits: List<Deposit>, today: LocalDate = DateUtils.today()): SummaryStats {
        val active = deposits.filter { it.isActive }
        var principal = 0.0
        var todayInterest = 0.0
        var interest = 0.0
        var valueNow = 0.0
        var valueAtMaturity = 0.0
        var expiring = 0
        active.forEach { d ->
            principal += d.principal
            todayInterest += InterestCalculator.dailyInterest(d.principal, d.annualRate)
            interest += InterestCalculator.interestEarned(d, today)
            valueNow += InterestCalculator.valueNow(d, today)
            valueAtMaturity += InterestCalculator.valueAtMaturity(d)
            val left = InterestCalculator.daysLeft(d, today)
            if (left in 0 until com.pxy.depositbook.util.RemindConfig.days) expiring++
        }
        return SummaryStats(
            totalPrincipal = principal,
            todayInterest = todayInterest,
            totalValueNow = valueNow,
            totalInterestEarned = interest,
            totalValueAtMaturity = valueAtMaturity,
            expiringSoonCount = expiring,
            activeCount = active.size,
        )
    }

    fun toUi(deposit: Deposit, today: LocalDate = DateUtils.today()): DepositUi = DepositUi(
        deposit = deposit,
        daysPassed = InterestCalculator.daysPassed(deposit, today),
        daysLeft = InterestCalculator.daysLeft(deposit, today),
        dailyInterest = InterestCalculator.dailyInterest(deposit.principal, deposit.annualRate),
        interestEarned = InterestCalculator.interestEarned(deposit, today),
        valueNow = InterestCalculator.valueNow(deposit, today),
        valueAtMaturity = InterestCalculator.valueAtMaturity(deposit),
        progress = InterestCalculator.progress(deposit, today),
    )

    fun toUiList(deposits: List<Deposit>, today: LocalDate = DateUtils.today()): List<DepositUi> =
        deposits.map { toUi(it, today) }

    fun groupByAccount(deposits: List<Deposit>, today: LocalDate = DateUtils.today()): List<GroupStat> {
        val active = deposits.filter { it.isActive }
        val total = active.sumOf { it.principal }.takeIf { it > 0 } ?: 1.0
        return active
            .groupBy { it.accountName }
            .map { (name, list) ->
                val p = list.sumOf { it.principal }
                val interestEarned = list.sumOf { InterestCalculator.interestEarned(it, today) }
                GroupStat(
                    name = name,
                    principal = p,
                    interest = interestEarned,
                    valueNow = p + interestEarned,
                    ratio = (p / total).toFloat(),
                )
            }
            .sortedByDescending { it.principal }
    }

    /**
     * 生成最近 N 个月的累计本金 + 累计利息趋势。
     * 以“存款存在的月份”为口径：某月的累计本金 = 该月月末已存入且未到期的本金（活期永不到期）。
     */
    fun monthlyTrend(deposits: List<Deposit>, months: Int = 6, today: LocalDate = DateUtils.today()): List<TrendPoint> {
        val result = mutableListOf<TrendPoint>()
        val active = deposits.filter { it.isActive }
        for (i in months - 1 downTo 0) {
            val target = today.minusMonths(i.toLong())
            val (principal, interest) = deriveAt(active, target)
            result += TrendPoint(
                monthLabel = "%d月".format(target.monthValue),
                principal = principal,
                interest = interest,
            )
        }
        return result
    }

    /** 该日期(含当天)存款是否在存：定期需 start<=date<=end；活期存入后永不到期 */
    private fun activeAt(d: Deposit, date: LocalDate): Boolean {
        val start = DateUtils.toDate(d.startDate)
        if (start.isAfter(date)) return false
        if (InterestCalculator.isDemand(d)) return true
        val end = DateUtils.toDate(d.endDate)
        return !end.isBefore(date)
    }

    /** 截至 date 该存单产生的利息（定期不超过到期日；活期按天累计不封顶） */
    private fun earnedAt(d: Deposit, date: LocalDate): Double {
        val start = DateUtils.toDate(d.startDate)
        val passed = java.time.temporal.ChronoUnit.DAYS.between(start, date).coerceAtLeast(0)
        val effective = if (InterestCalculator.isDemand(d)) passed else {
            val end = DateUtils.toDate(d.endDate)
            val total = java.time.temporal.ChronoUnit.DAYS.between(start, end).coerceAtLeast(0)
            passed.coerceAtMost(total)
        }
        return InterestCalculator.dailyInterest(d.principal, d.annualRate) * effective
    }

    /** 推算 date 当天的在存本金与累计利息（用于没有快照的历史月份/年份） */
    private fun deriveAt(active: List<Deposit>, date: LocalDate): Pair<Double, Double> {
        var principal = 0.0
        var interest = 0.0
        active.forEach { d ->
            if (!activeAt(d, date)) return@forEach
            principal += d.principal
            interest += earnedAt(d, date)
        }
        return principal to interest
    }

    private fun periodLabel(ym: String): String {
        val parts = ym.split("-")
        val y = parts.getOrNull(0) ?: return ym
        val m = parts.getOrNull(1)?.toIntOrNull() ?: return ym
        return if (I18n.isZh) "${y}年${m}月" else ym
    }

    /**
     * 某月本金口径：
     * - 该月有月末快照（含手工修改）→ 直接取快照本金；
     * - 无快照 → 沿用上一记录的本金，仅在该月有新增存入时累加上新增本金；
     *   没有资金变化的月份不再因到期/推算口径变化导致本金回落。
     */
    private fun carriedPrincipalAt(
        active: List<Deposit>,
        history: List<AssetSnapshot>,
        targetYm: String,
        today: LocalDate,
    ): Double {
        fun parseYm(ym: String): java.time.YearMonth? = runCatching {
            val parts = ym.split("-")
            java.time.YearMonth.of(parts[0].toInt(), parts[1].toInt())
        }.getOrNull()

        val target = parseYm(targetYm) ?: return 0.0
        val snapshots = history.groupBy { it.day.take(7) }
            .mapValues { (_, list) -> list.maxBy { it.day } }
        val starts = active
            .groupBy { java.time.YearMonth.from(DateUtils.toDate(it.startDate)) }
            .mapValues { (_, list) -> list.sumOf { it.principal } }
        val earliestHistory = history.mapNotNull { parseYm(it.day.take(7)) }.minOrNull()
        val earliestStart = active.map { java.time.YearMonth.from(DateUtils.toDate(it.startDate)) }.minOrNull()
        val earliest = listOfNotNull(earliestHistory, earliestStart).minOrNull() ?: target
        if (target.isBefore(earliest)) {
            val anchor = if (target.year == today.year && target.monthValue == today.monthValue) today else target.atEndOfMonth()
            return deriveAt(active, anchor).first
        }
        var carried = 0.0
        var cursor = earliest
        while (!cursor.isAfter(target)) {
            val snap = snapshots["%04d-%02d".format(cursor.year, cursor.monthValue)]
            if (snap != null) carried = snap.totalPrincipal
            else carried += starts[cursor] ?: 0.0
            cursor = cursor.plusMonths(1)
        }
        return carried
    }

    /** 计算指定月份（yyyy-MM）的本金、已获利息、预期收益（优先月末快照，否则按存单推算） */
    fun periodPoint(
        deposits: List<Deposit>,
        history: List<AssetSnapshot>,
        ym: String,
        today: LocalDate = DateUtils.today(),
    ): PeriodPoint {
        val parts = ym.split("-")
        val year = parts.getOrNull(0)?.toIntOrNull() ?: today.year
        val month = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 12) ?: today.monthValue
        val ymon = java.time.YearMonth.of(year, month)
        val anchor = if (year == today.year && month == today.monthValue) today else ymon.atEndOfMonth()
        val snap = history.filter { it.day.startsWith(ym) }.maxByOrNull { it.day }
        val active = deposits.filter { it.isActive }
        val held = active.filter { activeAt(it, anchor) }
        val derived = deriveAt(active, anchor)
        val carriedPrincipal = carriedPrincipalAt(active, history, ym, today)
        val expected = held.sumOf { d ->
            if (InterestCalculator.isDemand(d)) InterestCalculator.expectedAnnualInterest(d)
            else InterestCalculator.interestAtMaturity(d)
        }
        return PeriodPoint(
            ym = ym,
            label = periodLabel(ym),
            principal = snap?.totalPrincipal ?: carriedPrincipal,
            earnedInterest = snap?.totalInterest ?: derived.second,
            expectedInterest = expected,
            activeCount = snap?.activeCount ?: held.size,
        )
    }

    /**
     * 所有可选对比月份（yyyy-MM 升序）：
     * 最近 maxMonths 个月 + 历史快照中出现过的月份，过滤掉本金和利息都为 0 且无快照的月份。
     */
    fun periods(
        deposits: List<Deposit>,
        history: List<AssetSnapshot>,
        maxMonths: Int = 12,
        today: LocalDate = DateUtils.today(),
    ): List<PeriodPoint> {
        val yms = linkedSetOf<String>()
        val snapMonths = history.map { it.day.take(7) }.toSet()
        for (i in maxMonths - 1 downTo 0) {
            yms.add("%04d-%02d".format(today.minusMonths(i.toLong()).year, today.minusMonths(i.toLong()).monthValue))
        }
        snapMonths.forEach { if (it.length == 7) yms.add(it) }
        return yms.sorted().map { periodPoint(deposits, history, it, today) }
            .filter { it.ym in snapMonths || it.principal > 0.0 || it.earnedInterest > 0.0 || it.expectedInterest > 0.0 }
    }

    /** 计算时间段范围内的期初/期末指标；起止月份必须存在于 periods 中 */
    fun rangeStat(points: List<PeriodPoint>, range: PeriodRange): PeriodRangeStat? {
        val ordered = points.sortedBy { it.ym }
        val start = ordered.firstOrNull { it.ym == range.startYm } ?: return null
        val end = ordered.lastOrNull { it.ym == range.endYm } ?: return null
        return PeriodRangeStat(start, end)
    }

    /**
     * 默认的两个对比时间段：
     * 数据不少于 6 个月时，B=最近 3 个月，A=再往前 3 个月；
     * 数据较少时按前后两半划分。
     */
    fun defaultPeriodRanges(points: List<PeriodPoint>): Pair<PeriodRange, PeriodRange>? {
        val asc = points.sortedBy { it.ym }
        if (asc.isEmpty()) return null
        val n = asc.size
        if (n == 1) {
            val only = PeriodRange(asc[0].ym, asc[0].ym)
            return only to only
        }
        if (n >= 6) {
            val b = PeriodRange(asc[n - 3].ym, asc[n - 1].ym)
            val a = PeriodRange(asc[n - 6].ym, asc[n - 4].ym)
            return a to b
        }
        val split = (n + 1) / 2
        val a = PeriodRange(asc[0].ym, asc[split - 1].ym)
        val b = PeriodRange(asc[split.coerceAtMost(n - 1)].ym, asc[n - 1].ym)
        return a to b
    }

    /**
     * 按月趋势（扩展版，供统计页趋势图使用）：
     * - 展示全部历史：从最早存单/历史快照所在月份到现在（不再限制 12 个月）
     * - 有历史快照的月份优先取快照（月末最后一天的记录），否则按存单推算
     * - 从第一个资产大于 0 的点开始显示，去掉前导零
     * - 跨年时月份标签带年份前缀（如 “25年8月”），否则仅显示 “8月”
     */
    fun monthlyTrendEx(
        deposits: List<Deposit>,
        history: List<AssetSnapshot> = emptyList(),
        today: LocalDate = DateUtils.today(),
    ): List<TrendPoint> {
        val snapshots = history.groupBy { it.day.take(7) }
            .mapValues { (_, list) -> list.maxBy { it.day } }
        val active = deposits.filter { it.isActive }

        fun parseYm(ym: String): java.time.YearMonth? = runCatching {
            val p = ym.split("-")
            java.time.YearMonth.of(p[0].toInt(), p[1].toInt())
        }.getOrNull()

        val earliestHistory = history.mapNotNull { parseYm(it.day.take(7)) }.minOrNull()
        val earliestStart = active.map { java.time.YearMonth.from(DateUtils.toDate(it.startDate)) }.minOrNull()
        val earliest = listOfNotNull(earliestHistory, earliestStart).minOrNull()
            ?: java.time.YearMonth.from(today)
        val current = java.time.YearMonth.from(today)

        val startsByMonth = active
            .groupBy { java.time.YearMonth.from(DateUtils.toDate(it.startDate)) }
            .mapValues { (_, list) -> list.sumOf { it.principal } }

        data class Pt(val date: LocalDate, val principal: Double, val interest: Double)
        val points = mutableListOf<Pt>()
        var carriedPrincipal = 0.0
        var cursor = earliest
        while (!cursor.isAfter(current)) {
            val snap = snapshots["%04d-%02d".format(cursor.year, cursor.monthValue)]
            val (p, interest) = if (snap != null) {
                carriedPrincipal = snap.totalPrincipal
                snap.totalPrincipal to snap.totalInterest
            } else {
                // 无快照：没有资金变化的月份沿用上一记录本金，有新增存入则累加
                carriedPrincipal += startsByMonth[cursor] ?: 0.0
                val anchor = if (cursor == current) today else cursor.atEndOfMonth()
                carriedPrincipal to deriveAt(active, anchor).second
            }
            points += Pt(cursor.atDay(1), p, interest)
            cursor = cursor.plusMonths(1)
        }
        return formatTrimmed(points.map { TrendPointHolder(it.date, it.principal, it.interest) }, today, monthly = true)
    }

    /**
     * 按年趋势：展示全部历史（最早存单/历史快照所在年份到现在，不再限制 12 年）；
     * 口径同上（快照年末/推算年末），从第一个资产大于 0 的年份开始，标签如 “2025年”。
     */
    fun yearlyTrendEx(
        deposits: List<Deposit>,
        history: List<AssetSnapshot> = emptyList(),
        today: LocalDate = DateUtils.today(),
    ): List<TrendPoint> {
        val snapshots = history.groupBy { it.day.take(4) }
            .mapValues { (_, list) -> list.maxBy { it.day } }
        val active = deposits.filter { it.isActive }

        val earliestHistoryYear = history.mapNotNull { it.day.take(4).toIntOrNull() }.minOrNull()
        val earliestStartYear = active.map { DateUtils.toDate(it.startDate).year }.minOrNull()
        val startYear = listOfNotNull(earliestHistoryYear, earliestStartYear).minOrNull() ?: today.year

        val startsByYear = active
            .groupBy { DateUtils.toDate(it.startDate).year }
            .mapValues { (_, list) -> list.sumOf { it.principal } }

        data class Pt(val date: LocalDate, val principal: Double, val interest: Double)
        val points = mutableListOf<Pt>()
        var carriedPrincipal = 0.0
        for (year in startYear..today.year) {
            val snap = snapshots[year.toString()]
            val (p, interest) = if (snap != null) {
                carriedPrincipal = snap.totalPrincipal
                snap.totalPrincipal to snap.totalInterest
            } else {
                carriedPrincipal += startsByYear[year] ?: 0.0
                val anchor = if (year == today.year) today else LocalDate.of(year, 12, 31)
                carriedPrincipal to deriveAt(active, anchor).second
            }
            points += Pt(LocalDate.of(year, 1, 1), p, interest)
        }
        return formatTrimmed(points.map { TrendPointHolder(it.date, it.principal, it.interest) }, today, monthly = false)
    }

    /** 中间结构：保留完整日期，便于裁剪后生成标签 */
    private data class TrendPointHolder(val date: LocalDate, val principal: Double, val interest: Double)

    /** 裁掉前导零后生成带标签的 TrendPoint 列表；无任何非零点则返回空 */
    private fun formatTrimmed(
        points: List<TrendPointHolder>,
        today: LocalDate,
        monthly: Boolean,
    ): List<TrendPoint> {
        val firstNonZero = points.indexOfFirst { it.principal + it.interest > 0.0 }
        if (firstNonZero < 0) return emptyList()
        val trimmed = points.drop(firstNonZero)
        if (monthly) {
            val spansYears = trimmed.any { it.date.year != today.year }
            return trimmed.map {
                val label = when {
                    spansYears && I18n.isZh -> "%02d年%d月".format(it.date.year % 100, it.date.monthValue)
                    spansYears -> "%d/%d".format(it.date.year % 100, it.date.monthValue)
                    I18n.isZh -> "%d月".format(it.date.monthValue)
                    else -> "%d".format(it.date.monthValue)
                }
                TrendPoint(
                    monthLabel = label,
                    principal = it.principal,
                    interest = it.interest,
                    ym = "%04d-%02d".format(it.date.year, it.date.monthValue),
                )
            }
        }
        return trimmed.map {
            TrendPoint(
                monthLabel = if (I18n.isZh) "%d年".format(it.date.year) else "%d".format(it.date.year),
                principal = it.principal,
                interest = it.interest,
                ym = "%04d-01".format(it.date.year),
            )
        }
    }
}
