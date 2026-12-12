package com.example.shop

import com.example.data.local.AutoPrintOrderEntity
import com.example.data.local.PrintJobEntity
import com.example.data.local.ShopTransactionEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class ShopReportPeriod(val label: String) {
    TODAY("Today"),
    WEEKLY("This Week"),
    MONTHLY("This Month"),
    ALL_TIME("All Time")
}

data class ShopIncomeSummary(
    val period: ShopReportPeriod,
    val totalIncome: Double = 0.0,
    val printingIncome: Double = 0.0,
    val photocopyIncome: Double = 0.0,
    val colorPrintIncome: Double = 0.0,
    val bwPrintIncome: Double = 0.0,
    val otherIncome: Double = 0.0,
    val cashReceived: Double = 0.0,
    val upiReceived: Double = 0.0,
    val cardReceived: Double = 0.0,
    val totalExpenses: Double = 0.0,
    val netProfit: Double = 0.0,
    val customerCount: Int = 0,
    val completedOrders: Int = 0,
    val pendingOrders: Int = 0,
    val transactionCount: Int = 0
)

data class PrinterPrintStat(
    val printerName: String,
    val totalJobs: Int,
    val successfulJobs: Int,
    val failedJobs: Int,
    val cancelledJobs: Int,
    val printedPages: Int
)

data class MonthlyPrintStat(
    val monthKey: String, // YYYY-MM
    val monthLabel: String, // e.g. Dec 2026
    val totalJobs: Int,
    val successfulJobs: Int,
    val failedJobs: Int,
    val printedPages: Int,
    val colorPages: Int,
    val bwPages: Int
)

data class PrintStatisticsSummary(
    val pagesPrintedToday: Int = 0,
    val bwPagesToday: Int = 0,
    val colorPagesToday: Int = 0,
    val totalPagesAllTime: Int = 0,
    val totalJobs: Int = 0,
    val successfulJobs: Int = 0,
    val failedJobs: Int = 0,
    val cancelledJobs: Int = 0,
    val printerWiseStats: List<PrinterPrintStat> = emptyList(),
    val monthlyStats: List<MonthlyPrintStat> = emptyList()
)

/**
 * Pure Kotlin analytics engine for Daily/Weekly/Monthly Shop Income, Expenses, Net Profit,
 * and Automatic Printing Statistics.
 *
 * Strictly enforces accurate print accounting:
 * - Only jobs with status COMPLETED or SENT are counted as successful prints & printed pages.
 * - FAILED and CANCELLED jobs are tracked separately and NEVER counted as successful prints.
 */
object ShopAnalyticsEngine {

    private val SUCCESS_JOB_STATUSES = setOf("COMPLETED", "SENT")
    private val PENDING_ORDER_STATUSES = setOf("PENDING_PAYMENT", "QUEUED_USB", "PRINTING")
    private val PRINTING_CATEGORIES = setOf("PRINTING", "COLOR_PRINT", "BW_PRINT", "PASSPORT")

    fun periodStartMillis(period: ShopReportPeriod, nowMs: Long = System.currentTimeMillis()): Long {
        if (period == ShopReportPeriod.ALL_TIME) return 0L
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return when (period) {
            ShopReportPeriod.TODAY -> cal.timeInMillis
            ShopReportPeriod.WEEKLY -> {
                cal.add(Calendar.DAY_OF_YEAR, -6)
                cal.timeInMillis
            }
            ShopReportPeriod.MONTHLY -> {
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.timeInMillis
            }
            ShopReportPeriod.ALL_TIME -> 0L
        }
    }

    fun computeIncomeSummary(
        transactions: List<ShopTransactionEntity>,
        autoPrintOrders: List<AutoPrintOrderEntity>,
        period: ShopReportPeriod,
        nowMs: Long = System.currentTimeMillis()
    ): ShopIncomeSummary {
        val startMs = periodStartMillis(period, nowMs)
        val filteredTx = transactions.filter { it.createdAtMs >= startMs && it.createdAtMs <= nowMs + 60_000L }
        val filteredOrders = autoPrintOrders.filter { it.createdAtMs >= startMs && it.createdAtMs <= nowMs + 60_000L }

        var totalIncome = 0.0
        var printingIncome = 0.0
        var photocopyIncome = 0.0
        var colorPrintIncome = 0.0
        var bwPrintIncome = 0.0
        var otherIncome = 0.0
        var cashReceived = 0.0
        var upiReceived = 0.0
        var cardReceived = 0.0
        var totalExpenses = 0.0

        val namedCustomers = linkedSetOf<String>()
        var walkInIncomeEntries = 0
        var manualCompletedOrders = 0

        for (tx in filteredTx) {
            val amount = tx.amount.coerceAtLeast(0.0)
            when (tx.type.uppercase(Locale.US)) {
                "EXPENSE" -> {
                    totalExpenses += amount
                }
                else -> {
                    totalIncome += amount
                    val cat = tx.category.uppercase(Locale.US)
                    val col = tx.colorMode.uppercase(Locale.US)

                    when {
                        cat == "PHOTOCOPY" -> photocopyIncome += amount
                        cat in PRINTING_CATEGORIES -> printingIncome += amount
                        else -> otherIncome += amount
                    }

                    if (cat == "COLOR_PRINT" || (col == "COLOR" && cat in PRINTING_CATEGORIES)) {
                        colorPrintIncome += amount
                    } else if (cat == "BW_PRINT" || (col == "BW" && cat in PRINTING_CATEGORIES)) {
                        bwPrintIncome += amount
                    }

                    when (tx.paymentMethod.uppercase(Locale.US)) {
                        "UPI" -> upiReceived += amount
                        "CARD" -> cardReceived += amount
                        else -> cashReceived += amount
                    }

                    val cust = tx.customerName.trim().lowercase(Locale.US)
                    if (cust.isNotBlank()) {
                        namedCustomers.add(cust)
                    } else {
                        walkInIncomeEntries++
                    }

                    if (tx.linkedOrderCode.isBlank()) {
                        manualCompletedOrders++
                    }
                }
            }
        }

        val completedAutoOrders = filteredOrders.count { it.status.equals("COMPLETED", ignoreCase = true) }
        val pendingAutoOrders = filteredOrders.count { it.status.uppercase(Locale.US) in PENDING_ORDER_STATUSES }
        filteredOrders.forEach { ord ->
            val cust = ord.customerName.trim().lowercase(Locale.US)
            if (cust.isNotBlank() && ord.status.equals("COMPLETED", ignoreCase = true)) {
                namedCustomers.add(cust)
            }
        }

        val customerCount = namedCustomers.size + walkInIncomeEntries
        val completedOrders = completedAutoOrders + manualCompletedOrders

        return ShopIncomeSummary(
            period = period,
            totalIncome = roundCurrency(totalIncome),
            printingIncome = roundCurrency(printingIncome),
            photocopyIncome = roundCurrency(photocopyIncome),
            colorPrintIncome = roundCurrency(colorPrintIncome),
            bwPrintIncome = roundCurrency(bwPrintIncome),
            otherIncome = roundCurrency(otherIncome),
            cashReceived = roundCurrency(cashReceived),
            upiReceived = roundCurrency(upiReceived),
            cardReceived = roundCurrency(cardReceived),
            totalExpenses = roundCurrency(totalExpenses),
            netProfit = roundCurrency(totalIncome - totalExpenses),
            customerCount = customerCount,
            completedOrders = completedOrders,
            pendingOrders = pendingAutoOrders,
            transactionCount = filteredTx.size
        )
    }

    /**
     * Computes live printing statistics directly from PrintJobEntity records.
     * NEVER counts FAILED or CANCELLED jobs as successful prints or printed pages.
     */
    fun computePrintStatistics(
        jobs: List<PrintJobEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): PrintStatisticsSummary {
        val todayStart = periodStartMillis(ShopReportPeriod.TODAY, nowMs)
        var pagesToday = 0
        var bwPagesToday = 0
        var colorPagesToday = 0
        var totalPagesAllTime = 0
        var successfulJobs = 0
        var failedJobs = 0
        var cancelledJobs = 0

        data class PrinterAcc(
            var total: Int = 0,
            var success: Int = 0,
            var failed: Int = 0,
            var cancelled: Int = 0,
            var pages: Int = 0
        )

        data class MonthAcc(
            val label: String,
            var total: Int = 0,
            var success: Int = 0,
            var failed: Int = 0,
            var pages: Int = 0,
            var colorPages: Int = 0,
            var bwPages: Int = 0
        )

        val byPrinter = linkedMapOf<String, PrinterAcc>()
        val byMonth = linkedMapOf<String, MonthAcc>()
        val monthKeyFmt = SimpleDateFormat("yyyy-MM", Locale.US)
        val monthLabelFmt = SimpleDateFormat("MMM yyyy", Locale.US)

        for (job in jobs) {
            val st = job.status.uppercase(Locale.US)
            val isSuccess = st in SUCCESS_JOB_STATUSES
            val isFailed = st == "FAILED"
            val isCancelled = st == "CANCELLED"
            val isColor = job.colorMode.equals("COLOR", ignoreCase = true)

            // Only successful jobs contribute to printed page counters
            val printedPages = if (isSuccess) {
                val basePages = if (job.completedPages > 0) job.completedPages else job.pages.coerceAtLeast(1)
                basePages * job.copies.coerceAtLeast(1)
            } else {
                0
            }

            if (isSuccess) {
                successfulJobs++
                totalPagesAllTime += printedPages
                val eventTime = if (job.completedAtMs > 0L) job.completedAtMs else job.createdAtMs
                if (eventTime >= todayStart) {
                    pagesToday += printedPages
                    if (isColor) colorPagesToday += printedPages else bwPagesToday += printedPages
                }
            } else if (isFailed) {
                failedJobs++
            } else if (isCancelled) {
                cancelledJobs++
            }

            val printerKey = job.printerName.ifBlank { "Unknown Printer" }
            val pAcc = byPrinter.getOrPut(printerKey) { PrinterAcc() }
            pAcc.total++
            if (isSuccess) {
                pAcc.success++
                pAcc.pages += printedPages
            } else if (isFailed) {
                pAcc.failed++
            } else if (isCancelled) {
                pAcc.cancelled++
            }

            val ts = if (job.completedAtMs > 0L) job.completedAtMs else job.createdAtMs
            val date = Date(ts)
            val mKey = monthKeyFmt.format(date)
            val mAcc = byMonth.getOrPut(mKey) { MonthAcc(label = monthLabelFmt.format(date)) }
            mAcc.total++
            if (isSuccess) {
                mAcc.success++
                mAcc.pages += printedPages
                if (isColor) mAcc.colorPages += printedPages else mAcc.bwPages += printedPages
            } else if (isFailed) {
                mAcc.failed++
            }
        }

        val printerStats = byPrinter.entries
            .map { (name, acc) ->
                PrinterPrintStat(
                    printerName = name,
                    totalJobs = acc.total,
                    successfulJobs = acc.success,
                    failedJobs = acc.failed,
                    cancelledJobs = acc.cancelled,
                    printedPages = acc.pages
                )
            }
            .sortedByDescending { it.printedPages }

        val monthlyStats = byMonth.entries
            .sortedByDescending { it.key }
            .map { (key, acc) ->
                MonthlyPrintStat(
                    monthKey = key,
                    monthLabel = acc.label,
                    totalJobs = acc.total,
                    successfulJobs = acc.success,
                    failedJobs = acc.failed,
                    printedPages = acc.pages,
                    colorPages = acc.colorPages,
                    bwPages = acc.bwPages
                )
            }

        return PrintStatisticsSummary(
            pagesPrintedToday = pagesToday,
            bwPagesToday = bwPagesToday,
            colorPagesToday = colorPagesToday,
            totalPagesAllTime = totalPagesAllTime,
            totalJobs = jobs.size,
            successfulJobs = successfulJobs,
            failedJobs = failedJobs,
            cancelledJobs = cancelledJobs,
            printerWiseStats = printerStats,
            monthlyStats = monthlyStats
        )
    }

    private fun roundCurrency(v: Double): Double = kotlin.math.round(v * 100.0) / 100.0
}
