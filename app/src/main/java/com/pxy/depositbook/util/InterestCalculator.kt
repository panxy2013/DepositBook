package com.pxy.depositbook.util

import com.pxy.depositbook.data.entity.Deposit
import java.time.LocalDate
import kotlin.math.roundToLong

/**
 * 利息计算，与 Excel “总账” 思路保持一致：
 * 日利息 = 本金 * 年化 / 365
 * 已获利息 = 日利息 * 已存天数
 * 预估资产 = 本金 + 已获利息
 */
object InterestCalculator {

    const val DAYS_PER_YEAR = 365.0

    fun dailyInterest(principal: Double, annualRate: Double): Double =
        principal * annualRate / DAYS_PER_YEAR

    fun daysPassed(deposit: Deposit, today: LocalDate = DateUtils.today()): Long =
        DateUtils.daysPassed(deposit.startDate, today)

    /** 是否为活期产品：按产品名包含「活期」识别，按天计息、永不到期 */
    fun isDemandName(name: String?): Boolean = name?.contains("活期") == true
    fun isDemand(deposit: Deposit): Boolean = isDemandName(deposit.productName)

    fun daysLeft(deposit: Deposit, today: LocalDate = DateUtils.today()): Long =
        if (isDemand(deposit)) Long.MAX_VALUE else DateUtils.daysLeft(deposit.endDate, today)

    /** 截止今天已产生的利息（定期不超过到期日；活期按天累计、不封顶） */
    fun interestEarned(deposit: Deposit, today: LocalDate = DateUtils.today()): Double {
        if (!deposit.isActive) return 0.0
        val passed = daysPassed(deposit, today).toDouble()
        val effective = if (isDemand(deposit)) passed else {
            val totalDays = DateUtils.daysBetween(deposit.startDate, deposit.endDate)
            passed.coerceAtMost(totalDays.toDouble())
        }
        return dailyInterest(deposit.principal, deposit.annualRate) * effective
    }

    /** 定期：到期时的总利息；活期：无到期日，返回到目前累计已获利息 */
    fun interestAtMaturity(deposit: Deposit): Double {
        if (isDemand(deposit)) return interestEarned(deposit)
        val totalDays = DateUtils.daysBetween(deposit.startDate, deposit.endDate)
        return dailyInterest(deposit.principal, deposit.annualRate) * totalDays
    }

    /** 活期预期年收益（按一年 365 天估算，供期间对比用） */
    fun expectedAnnualInterest(deposit: Deposit): Double =
        dailyInterest(deposit.principal, deposit.annualRate) * DAYS_PER_YEAR

    /** 截止今日 本金 + 已获利息 */
    fun valueNow(deposit: Deposit, today: LocalDate = DateUtils.today()): Double =
        deposit.principal + interestEarned(deposit, today)

    /** 定期：到期预估本金 + 利息；活期：当前本息（按天计息、永不发行到期） */
    fun valueAtMaturity(deposit: Deposit): Double =
        deposit.principal + interestAtMaturity(deposit)

    /** 进度 0..1（活期永不到期，无进度概念，返回 0） */
    fun progress(deposit: Deposit, today: LocalDate = DateUtils.today()): Float {
        if (isDemand(deposit)) return 0f
        val total = DateUtils.daysBetween(deposit.startDate, deposit.endDate).toFloat()
        if (total <= 0f) return 1f
        return (daysPassed(deposit, today) / total).coerceIn(0f, 1f)
    }

    fun round2(v: Double): Double = (v * 100).roundToLong() / 100.0
}
