package com.example.shop

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.example.data.local.CustomerRecordEntity
import com.example.data.local.ShopTransactionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BackupTransactionDto(
    val type: String,
    val category: String,
    val colorMode: String = "NONE",
    val paymentMethod: String = "CASH",
    val amount: Double,
    val customerName: String = "",
    val customerPhone: String = "",
    val notes: String = "",
    val pages: Int = 0,
    val linkedOrderCode: String = "",
    val createdAtMs: Long
)

data class BackupCustomerDto(
    val name: String,
    val phone: String = "",
    val notes: String = "",
    val totalSpent: Double = 0.0,
    val totalOrders: Int = 0,
    val lastVisitMs: Long
)

data class EasyPrintShopBackup(
    val schemaVersion: Int = 1,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val shopName: String = "Easy Print Shop",
    val transactions: List<BackupTransactionDto> = emptyList(),
    val customers: List<BackupCustomerDto> = emptyList()
)

/**
 * Exports Shop Income & Print Statistics reports to:
 * - Native A4 PDF (via Android PdfDocument)
 * - Native Multi-Sheet Excel Workbook (.xls SpreadsheetML — opens in Excel, Sheets, WPS)
 * - Local Offline JSON Backup & Restore (zero-dependency pure Kotlin — 100% JVM & Android compatible)
 */
object ShopReportExporter {

    fun buildBackupJson(
        shopName: String,
        transactions: List<ShopTransactionEntity>,
        customers: List<CustomerRecordEntity>,
        exportedAtMs: Long = System.currentTimeMillis()
    ): String {
        val sb = StringBuilder(2048)
        sb.appendLine("{")
        sb.appendLine("""  "schemaVersion": 1,""")
        sb.appendLine("""  "exportedAtMs": $exportedAtMs,""")
        sb.appendLine("""  "shopName": ${jsonString(shopName)},""")
        sb.appendLine("""  "transactions": [""")
        transactions.forEachIndexed { idx, tx ->
            sb.appendLine("    {")
            sb.appendLine("""      "type": ${jsonString(tx.type)},""")
            sb.appendLine("""      "category": ${jsonString(tx.category)},""")
            sb.appendLine("""      "colorMode": ${jsonString(tx.colorMode)},""")
            sb.appendLine("""      "paymentMethod": ${jsonString(tx.paymentMethod)},""")
            sb.appendLine("""      "amount": ${tx.amount},""")
            sb.appendLine("""      "customerName": ${jsonString(tx.customerName)},""")
            sb.appendLine("""      "customerPhone": ${jsonString(tx.customerPhone)},""")
            sb.appendLine("""      "notes": ${jsonString(tx.notes)},""")
            sb.appendLine("""      "pages": ${tx.pages},""")
            sb.appendLine("""      "linkedOrderCode": ${jsonString(tx.linkedOrderCode)},""")
            sb.appendLine("""      "createdAtMs": ${tx.createdAtMs}""")
            sb.append("    }")
            if (idx < transactions.lastIndex) sb.append(",")
            sb.appendLine()
        }
        sb.appendLine("  ],")
        sb.appendLine("""  "customers": [""")
        customers.forEachIndexed { idx, c ->
            sb.appendLine("    {")
            sb.appendLine("""      "name": ${jsonString(c.name)},""")
            sb.appendLine("""      "phone": ${jsonString(c.phone)},""")
            sb.appendLine("""      "notes": ${jsonString(c.notes)},""")
            sb.appendLine("""      "totalSpent": ${c.totalSpent},""")
            sb.appendLine("""      "totalOrders": ${c.totalOrders},""")
            sb.appendLine("""      "lastVisitMs": ${c.lastVisitMs}""")
            sb.append("    }")
            if (idx < customers.lastIndex) sb.append(",")
            sb.appendLine()
        }
        sb.appendLine("  ]")
        sb.append("}")
        return sb.toString()
    }

    @Suppress("UNCHECKED_CAST")
    fun parseBackupJson(rawJson: String): Result<Pair<List<ShopTransactionEntity>, List<CustomerRecordEntity>>> =
        runCatching {
            val root = SimpleJsonParser(rawJson).parseValue() as? Map<String, Any?>
                ?: error("Invalid backup JSON: expected root object")

            val rawTx = root["transactions"] as? List<*> ?: emptyList<Any?>()
            val txList = rawTx.mapNotNull { entry ->
                val obj = entry as? Map<String, Any?> ?: return@mapNotNull null
                ShopTransactionEntity(
                    type = obj["type"]?.toString() ?: "INCOME",
                    category = obj["category"]?.toString() ?: "PRINTING",
                    colorMode = obj["colorMode"]?.toString() ?: "NONE",
                    paymentMethod = obj["paymentMethod"]?.toString() ?: "CASH",
                    amount = (obj["amount"] as? Number)?.toDouble() ?: 0.0,
                    customerName = obj["customerName"]?.toString() ?: "",
                    customerPhone = obj["customerPhone"]?.toString() ?: "",
                    notes = obj["notes"]?.toString() ?: "",
                    pages = (obj["pages"] as? Number)?.toInt() ?: 0,
                    linkedOrderCode = obj["linkedOrderCode"]?.toString() ?: "",
                    createdAtMs = (obj["createdAtMs"] as? Number)?.toLong() ?: System.currentTimeMillis()
                )
            }

            val rawCust = root["customers"] as? List<*> ?: emptyList<Any?>()
            val custList = rawCust.mapNotNull { entry ->
                val obj = entry as? Map<String, Any?> ?: return@mapNotNull null
                val name = obj["name"]?.toString()?.trim().orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                CustomerRecordEntity(
                    name = name,
                    phone = obj["phone"]?.toString() ?: "",
                    notes = obj["notes"]?.toString() ?: "",
                    totalSpent = (obj["totalSpent"] as? Number)?.toDouble() ?: 0.0,
                    totalOrders = (obj["totalOrders"] as? Number)?.toInt() ?: 0,
                    lastVisitMs = (obj["lastVisitMs"] as? Number)?.toLong() ?: System.currentTimeMillis()
                )
            }
            txList to custList
        }

    private fun jsonString(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format(Locale.US, "\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private class SimpleJsonParser(private val src: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) error("Unexpected end of JSON")
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> error("Unexpected token '${src[pos]}' at index $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> error("Expected ',' or '}' at index $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> error("Expected ',' or ']' at index $pos")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) error("Unterminated escape sequence")
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) error("Incomplete unicode escape")
                                val hex = src.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            error("Unterminated string literal")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (peek() == '-') pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
            var isFloat = false
            if (peek() == '.') {
                isFloat = true
                pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (peek() == 'e' || peek() == 'E') {
                isFloat = true
                pos++
                if (peek() == '+' || peek() == '-') pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            val token = src.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLong()
        }

        private fun parseLiteral(expected: String, result: Any?): Any? {
            if (!src.startsWith(expected, pos)) error("Expected '$expected' at index $pos")
            pos += expected.length
            return result
        }

        private fun expect(ch: Char) {
            if (pos >= src.length || src[pos] != ch) error("Expected '$ch' at index $pos")
            pos++
        }

        private fun peek(): Char? = if (pos < src.length) src[pos] else null

        private fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }

    /**
     * Generates a real multi-sheet Excel (.xls SpreadsheetML XML) string (JVM unit-testable).
     */
    fun buildExcelWorkbookXml(
        shopName: String,
        currencySymbol: String,
        income: ShopIncomeSummary,
        printStats: PrintStatisticsSummary,
        transactions: List<ShopTransactionEntity>,
        customers: List<CustomerRecordEntity>
    ): String {
        val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val sb = StringBuilder(4096)
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<?mso-application progid="Excel.Sheet"?>""")
        sb.appendLine("""<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet" xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">""")

        // Sheet 1: Summary
        sb.appendLine("""  <Worksheet ss:Name="Summary"><Table>""")
        sb.appendRow("Shop Name", shopName)
        sb.appendRow("Report Period", income.period.label)
        sb.appendRow("Generated At", dateFmt.format(Date()))
        sb.appendRow("", "")
        sb.appendRow("Metric", "Value")
        sb.appendRow("Total Income", "$currencySymbol${"%.2f".format(income.totalIncome)}")
        sb.appendRow("Printing Income", "$currencySymbol${"%.2f".format(income.printingIncome)}")
        sb.appendRow("Photocopy / Xerox Income", "$currencySymbol${"%.2f".format(income.photocopyIncome)}")
        sb.appendRow("Colour Printing Income", "$currencySymbol${"%.2f".format(income.colorPrintIncome)}")
        sb.appendRow("Black & White Printing Income", "$currencySymbol${"%.2f".format(income.bwPrintIncome)}")
        sb.appendRow("Other Income", "$currencySymbol${"%.2f".format(income.otherIncome)}")
        sb.appendRow("Total Cash Received", "$currencySymbol${"%.2f".format(income.cashReceived)}")
        sb.appendRow("Total UPI Received", "$currencySymbol${"%.2f".format(income.upiReceived)}")
        sb.appendRow("Total Expenses", "$currencySymbol${"%.2f".format(income.totalExpenses)}")
        sb.appendRow("Net Profit", "$currencySymbol${"%.2f".format(income.netProfit)}")
        sb.appendRow("Customers Served", income.customerCount.toString())
        sb.appendRow("Completed Orders", income.completedOrders.toString())
        sb.appendRow("Pending Orders", income.pendingOrders.toString())
        sb.appendRow("Pages Printed Today", printStats.pagesPrintedToday.toString())
        sb.appendRow("B&W Pages Today", printStats.bwPagesToday.toString())
        sb.appendRow("Colour Pages Today", printStats.colorPagesToday.toString())
        sb.appendRow("Successful Print Jobs", printStats.successfulJobs.toString())
        sb.appendRow("Failed Print Jobs", printStats.failedJobs.toString())
        sb.appendRow("Cancelled Print Jobs", printStats.cancelledJobs.toString())
        sb.appendLine("""  </Table></Worksheet>""")

        // Sheet 2: Income & Expenses Ledger
        sb.appendLine("""  <Worksheet ss:Name="Income_Expenses"><Table>""")
        sb.appendRow("Date", "Type", "Category", "Color Mode", "Payment", "Amount", "Customer", "Pages", "Notes")
        transactions.forEach { tx ->
            sb.appendRow(
                dateFmt.format(Date(tx.createdAtMs)),
                tx.type,
                tx.category,
                tx.colorMode,
                tx.paymentMethod,
                "%.2f".format(tx.amount),
                tx.customerName,
                tx.pages.toString(),
                tx.notes
            )
        }
        sb.appendLine("""  </Table></Worksheet>""")

        // Sheet 3: Printer Statistics
        sb.appendLine("""  <Worksheet ss:Name="Print_Statistics"><Table>""")
        sb.appendRow("Printer Name", "Total Jobs", "Successful Jobs", "Failed Jobs", "Cancelled Jobs", "Printed Pages")
        printStats.printerWiseStats.forEach { ps ->
            sb.appendRow(
                ps.printerName,
                ps.totalJobs.toString(),
                ps.successfulJobs.toString(),
                ps.failedJobs.toString(),
                ps.cancelledJobs.toString(),
                ps.printedPages.toString()
            )
        }
        sb.appendLine("""  </Table></Worksheet>""")

        // Sheet 4: Customers
        sb.appendLine("""  <Worksheet ss:Name="Customers"><Table>""")
        sb.appendRow("Customer Name", "Phone", "Orders", "Total Spent", "Last Visit", "Notes")
        customers.forEach { c ->
            sb.appendRow(
                c.name,
                c.phone,
                c.totalOrders.toString(),
                "%.2f".format(c.totalSpent),
                dateFmt.format(Date(c.lastVisitMs)),
                c.notes
            )
        }
        sb.appendLine("""  </Table></Worksheet>""")
        sb.appendLine("""</Workbook>""")
        return sb.toString()
    }

    suspend fun exportReportExcel(
        shopName: String,
        currencySymbol: String,
        income: ShopIncomeSummary,
        printStats: PrintStatisticsSummary,
        transactions: List<ShopTransactionEntity>,
        customers: List<CustomerRecordEntity>,
        outputFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val xml = buildExcelWorkbookXml(shopName, currencySymbol, income, printStats, transactions, customers)
            outputFile.parentFile?.mkdirs()
            outputFile.writeText(xml, Charsets.UTF_8)
            outputFile
        }
    }

    suspend fun exportReportPdf(
        shopName: String,
        currencySymbol: String,
        income: ShopIncomeSummary,
        printStats: PrintStatisticsSummary,
        transactions: List<ShopTransactionEntity>,
        outputFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val pdf = PdfDocument()
            val pageW = 595 // A4 width in pt
            val pageH = 842 // A4 height in pt
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A")
                textSize = 18f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#475569")
                textSize = 10.5f
            }
            val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1D4ED8")
                textSize = 13f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1E293B")
                textSize = 10.5f
            }
            val boldBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A")
                textSize = 11f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val dividerPaint = Paint().apply {
                color = Color.parseColor("#CBD5E1")
                strokeWidth = 1f
            }

            val dateFmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
            var y = 44f
            val left = 36f
            val right = pageW - 36f

            canvas.drawText("$shopName — Business Report (${income.period.label})", left, y, titlePaint)
            y += 18f
            canvas.drawText("Generated on ${dateFmt.format(Date())} • Offline Local Shop Ledger", left, y, subPaint)
            y += 12f
            canvas.drawLine(left, y, right, y, dividerPaint)
            y += 22f

            // Section 1: Income & Expense Summary
            canvas.drawText("1. Income, Expenses & Net Profit", left, y, sectionPaint)
            y += 18f
            val financialRows = listOf(
                "Total Income" to "$currencySymbol${"%.2f".format(income.totalIncome)}",
                "Printing Income" to "$currencySymbol${"%.2f".format(income.printingIncome)}",
                "Photocopy / Xerox Income" to "$currencySymbol${"%.2f".format(income.photocopyIncome)}",
                "Colour Printing Income" to "$currencySymbol${"%.2f".format(income.colorPrintIncome)}",
                "Black & White Printing Income" to "$currencySymbol${"%.2f".format(income.bwPrintIncome)}",
                "Other Income" to "$currencySymbol${"%.2f".format(income.otherIncome)}",
                "Cash Received / UPI Received" to "$currencySymbol${"%.2f".format(income.cashReceived)}  /  $currencySymbol${"%.2f".format(income.upiReceived)}",
                "Total Expenses" to "$currencySymbol${"%.2f".format(income.totalExpenses)}",
                "Net Profit" to "$currencySymbol${"%.2f".format(income.netProfit)}",
                "Customers / Completed / Pending" to "${income.customerCount} customers  •  ${income.completedOrders} completed  •  ${income.pendingOrders} pending"
            )
            financialRows.forEach { (k, v) ->
                val p = if (k == "Net Profit" || k == "Total Income") boldBodyPaint else bodyPaint
                canvas.drawText(k, left + 8f, y, p)
                canvas.drawText(v, 280f, y, p)
                y += 16f
            }

            y += 10f
            canvas.drawLine(left, y, right, y, dividerPaint)
            y += 22f

            // Section 2: Automatic Printing Statistics
            canvas.drawText("2. Automatic Printing Statistics", left, y, sectionPaint)
            y += 18f
            val printRows = listOf(
                "Pages Printed Today" to "${printStats.pagesPrintedToday} pages (B&W: ${printStats.bwPagesToday}, Colour: ${printStats.colorPagesToday})",
                "Total Pages All-Time" to "${printStats.totalPagesAllTime} pages",
                "Print Jobs Breakdown" to "Total: ${printStats.totalJobs}  •  Successful: ${printStats.successfulJobs}  •  Failed: ${printStats.failedJobs}  •  Cancelled: ${printStats.cancelledJobs}"
            )
            printRows.forEach { (k, v) ->
                canvas.drawText(k, left + 8f, y, bodyPaint)
                canvas.drawText(v, 200f, y, boldBodyPaint)
                y += 16f
            }

            if (printStats.printerWiseStats.isNotEmpty()) {
                y += 6f
                canvas.drawText("Printer-Wise Output:", left + 8f, y, boldBodyPaint)
                y += 15f
                printStats.printerWiseStats.take(5).forEach { ps ->
                    canvas.drawText(
                        "• ${ps.printerName.take(28)}: ${ps.printedPages} pages (${ps.successfulJobs} ok, ${ps.failedJobs} failed)",
                        left + 16f,
                        y,
                        bodyPaint
                    )
                    y += 14f
                }
            }

            y += 10f
            canvas.drawLine(left, y, right, y, dividerPaint)
            y += 22f

            // Section 3: Recent Transactions
            canvas.drawText("3. Recent Ledger Entries (Latest ${minOf(transactions.size, 14)})", left, y, sectionPaint)
            y += 18f
            val shortDate = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())
            transactions.take(14).forEach { tx ->
                if (y > pageH - 46f) return@forEach
                val sign = if (tx.type == "EXPENSE") "-" else "+"
                val line = "${shortDate.format(Date(tx.createdAtMs))}  |  ${tx.category} (${tx.paymentMethod})  |  $sign$currencySymbol${"%.0f".format(tx.amount)}  ${tx.customerName.take(18)}"
                canvas.drawText(line, left + 8f, y, bodyPaint)
                y += 14f
            }

            pdf.finishPage(page)
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { fos -> pdf.writeTo(fos) }
            pdf.close()
            outputFile
        }
    }

    private fun StringBuilder.appendRow(vararg cells: String) {
        append("    <Row>")
        cells.forEach { raw ->
            val escaped = raw
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;")
            append("""<Cell><Data ss:Type="String">$escaped</Data></Cell>""")
        }
        appendLine("</Row>")
    }
}
