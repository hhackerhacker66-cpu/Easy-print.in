package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.AutoPrintOrderEntity
import com.example.data.local.CustomerRecordEntity
import com.example.data.local.ShopTransactionEntity
import com.example.data.model.AppSettings
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrinterStatus
import com.example.shop.PrintStatisticsSummary
import com.example.shop.ShopAnalyticsEngine
import com.example.shop.ShopIncomeSummary
import com.example.shop.ShopReportPeriod
import com.example.ui.EasyPrintViewModel
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.EasyPrintEmptyStateCard
import com.example.ui.components.EasyPrintOutlinedButton
import com.example.ui.components.EasyPrintPrimaryButton
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ShopDashboardScreen(
    viewModel: EasyPrintViewModel,
    settings: AppSettings,
    transactions: List<ShopTransactionEntity>,
    customers: List<CustomerRecordEntity>,
    autoPrintOrders: List<AutoPrintOrderEntity>,
    printStats: PrintStatisticsSummary,
    activePrinter: DiscoveredPrinter?,
    onOpenPrinters: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenFiles: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedPeriod by remember { mutableStateOf(ShopReportPeriod.TODAY) }
    var showAddIncomeDialog by remember { mutableStateOf(false) }
    var showAddExpenseDialog by remember { mutableStateOf(false) }
    var showCustomerDialog by remember { mutableStateOf(false) }
    var editingCustomer by remember { mutableStateOf<CustomerRecordEntity?>(null) }

    val currency = settings.autoPrintCurrencySymbol.ifBlank { "₹" }
    val dateFmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }

    val periodSummary = remember(transactions, autoPrintOrders, selectedPeriod) {
        ShopAnalyticsEngine.computeIncomeSummary(transactions, autoPrintOrders, selectedPeriod)
    }
    val periodTransactions = remember(transactions, selectedPeriod) {
        val startMs = ShopAnalyticsEngine.periodStartMillis(selectedPeriod)
        transactions.filter { it.createdAtMs >= startMs }
    }

    val backupSaver = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportLocalShopBackupToUri(uri)
    }

    val backupRestorer = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.restoreLocalShopBackupFromUri(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("shop_dashboard_screen")
    ) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Income", maxLines = 1) },
                icon = { Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Print Stats", maxLines = 1) },
                icon = { Icon(Icons.Rounded.Assessment, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("Reports", maxLines = 1) },
                icon = { Icon(Icons.Rounded.People, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Period Selector Strip (shown on Income & Reports tabs)
            if (selectedTab != 1) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ShopReportPeriod.entries.forEach { period ->
                            FilterChip(
                                selected = selectedPeriod == period,
                                onClick = { selectedPeriod = period },
                                label = { Text(period.label) }
                            )
                        }
                    }
                }
            }

            when (selectedTab) {
                // ==================== TAB 0: DAILY / PERIOD SHOP INCOME DASHBOARD ====================
                0 -> {
                    item {
                        ShopIncomeHeroCard(
                            summary = periodSummary,
                            currency = currency,
                            onAddIncome = { showAddIncomeDialog = true },
                            onAddExpense = { showAddExpenseDialog = true }
                        )
                    }

                    item {
                        ShopCategoryBreakdownCard(
                            summary = periodSummary,
                            currency = currency
                        )
                    }

                    // Quick Shop Navigation Shortcuts (Printer Status, Print Queue, PDF History)
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val printerReady = activePrinter != null &&
                                activePrinter.status != PrinterStatus.OFFLINE &&
                                activePrinter.status != PrinterStatus.DISCONNECTED
                            ShopQuickShortcutChip(
                                icon = Icons.Rounded.Router,
                                title = if (printerReady) "Printer Ready" else "Printers",
                                subtitle = activePrinter?.name?.take(14) ?: "Connect",
                                accent = if (printerReady) StatusGreen else StatusAmber,
                                onClick = onOpenPrinters,
                                modifier = Modifier.weight(1f)
                            )
                            ShopQuickShortcutChip(
                                icon = Icons.Rounded.Queue,
                                title = "Print Queue",
                                subtitle = "${printStats.pagesPrintedToday} pg today",
                                accent = MaterialTheme.colorScheme.primary,
                                onClick = onOpenQueue,
                                modifier = Modifier.weight(1f)
                            )
                            ShopQuickShortcutChip(
                                icon = Icons.Rounded.FolderOpen,
                                title = "PDF History",
                                subtitle = "Saved Files",
                                accent = MaterialTheme.colorScheme.secondary,
                                onClick = onOpenFiles,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    item {
                        Text(
                            text = "${selectedPeriod.label} Ledger (${periodTransactions.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (periodTransactions.isEmpty()) {
                        item {
                            EasyPrintEmptyStateCard(
                                icon = Icons.Rounded.AccountBalanceWallet,
                                title = "No Entries for ${selectedPeriod.label}",
                                subtitle = "Tap + Add Income or + Add Expense above, or confirm Auto Print counter orders to automatically build your shop ledger."
                            )
                        }
                    } else {
                        items(periodTransactions, key = { it.id }) { tx ->
                            val isExp = tx.type == "EXPENSE"
                            EasyPrintCard(contentPadding = PaddingValues(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = formatCategoryLabel(tx.category),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            StatusPillBadge(
                                                text = if (isExp) "EXPENSE" else tx.paymentMethod,
                                                dotColor = if (isExp) StatusRed else StatusGreen
                                            )
                                        }
                                        val detailLine = buildList {
                                            if (tx.customerName.isNotBlank()) add(tx.customerName)
                                            if (tx.pages > 0) add("${tx.pages} pg")
                                            if (tx.notes.isNotBlank()) add(tx.notes)
                                        }.joinToString(" • ")
                                        if (detailLine.isNotBlank()) {
                                            Text(
                                                text = detailLine,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Text(
                                            text = dateFmt.format(Date(tx.createdAtMs)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = "${if (isExp) "-" else "+"}$currency${formatMoney(tx.amount)}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (isExp) StatusRed else StatusGreen
                                    )
                                    IconButton(onClick = { viewModel.deleteShopTransaction(tx.id) }) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete ledger entry",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ==================== TAB 1: AUTOMATIC PRINTING STATISTICS ====================
                1 -> {
                    item {
                        EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Today's Printing Output", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    StatusPillBadge(text = "LIVE COUNTERS", dotColor = StatusGreen)
                                }
                                Text(
                                    "Updated automatically from completed print jobs. Failed and cancelled jobs are never counted as printed pages.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ShopStatBox("Pages Today", "${printStats.pagesPrintedToday}", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                                    ShopStatBox("B&W Pages", "${printStats.bwPagesToday}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                                    ShopStatBox("Colour Pages", "${printStats.colorPagesToday}", StatusAmber, Modifier.weight(1f))
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ShopStatBox("Total Jobs", "${printStats.totalJobs}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                                    ShopStatBox("Success", "${printStats.successfulJobs}", StatusGreen, Modifier.weight(1f))
                                    ShopStatBox("Failed", "${printStats.failedJobs}", StatusRed, Modifier.weight(1f))
                                    ShopStatBox("Cancelled", "${printStats.cancelledJobs}", StatusAmber, Modifier.weight(1f))
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("All-Time Printed Pages", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "${printStats.totalPagesAllTime} pages",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }

                    // Printer-Wise Print Statistics
                    item {
                        EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Printer-Wise Statistics", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                if (printStats.printerWiseStats.isEmpty()) {
                                    Text(
                                        "No printer activity recorded yet. Complete a print job to see per-printer page counters.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    printStats.printerWiseStats.forEach { ps ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(ps.printerName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(
                                                    "${ps.successfulJobs} ok • ${ps.failedJobs} failed • ${ps.cancelledJobs} cancelled",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Text(
                                                "${ps.printedPages} pg",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                    }
                                }
                            }
                        }
                    }

                    // Monthly Printing Statistics
                    item {
                        EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Monthly Printing Statistics", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                if (printStats.monthlyStats.isEmpty()) {
                                    Text(
                                        "Monthly page statistics will appear here automatically as jobs complete.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    printStats.monthlyStats.forEach { ms ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(ms.monthLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                                Text(
                                                    "B&W: ${ms.bwPages} pg • Colour: ${ms.colorPages} pg • ${ms.successfulJobs} ok / ${ms.failedJobs} failed",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Text(
                                                "${ms.printedPages} pg",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                    }
                                }
                            }
                        }
                    }
                }

                // ==================== TAB 2: REPORTS, BACKUP & CUSTOMERS ====================
                2 -> {
                    item {
                        EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Export ${selectedPeriod.label} Report", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "Generate offline PDF or multi-sheet Excel reports of your shop income, expenses, print counters, and customer ledger.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    EasyPrintPrimaryButton(
                                        text = "Export PDF",
                                        icon = Icons.Rounded.PictureAsPdf,
                                        onClick = {
                                            viewModel.exportShopReportPdf(selectedPeriod) { file ->
                                                viewModel.shareFile(file)
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("shop_export_pdf_button")
                                    )
                                    EasyPrintOutlinedButton(
                                        text = "Export Excel",
                                        icon = Icons.Rounded.TableChart,
                                        onClick = {
                                            viewModel.exportShopReportExcel(selectedPeriod) { file ->
                                                viewModel.shareFile(file)
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("shop_export_excel_button")
                                    )
                                }
                            }
                        }
                    }

                    // Local Offline Backup & Restore Card
                    item {
                        EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Local Backup & Restore (Offline)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "All records stay 100% private on this device. Save a local JSON backup or restore it anytime.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    EasyPrintOutlinedButton(
                                        text = "Backup JSON",
                                        icon = Icons.Rounded.Backup,
                                        onClick = {
                                            backupSaver.launch("EasyPrint_ShopBackup_${System.currentTimeMillis() % 100000}.json")
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("shop_backup_json_button")
                                    )
                                    EasyPrintOutlinedButton(
                                        text = "Restore JSON",
                                        icon = Icons.Rounded.Restore,
                                        onClick = {
                                            backupRestorer.launch(arrayOf("application/json", "text/plain", "*/*"))
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("shop_restore_json_button")
                                    )
                                }
                            }
                        }
                    }

                    // Customer History Section
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Customer History (${customers.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            EasyPrintOutlinedButton(
                                text = "Add Customer",
                                icon = Icons.Rounded.PersonAdd,
                                onClick = {
                                    editingCustomer = null
                                    showCustomerDialog = true
                                }
                            )
                        }
                    }

                    if (customers.isEmpty()) {
                        item {
                            EasyPrintEmptyStateCard(
                                icon = Icons.Rounded.People,
                                title = "No Customers Recorded Yet",
                                subtitle = "Add regular shop customers here or record income with a customer name to track repeat visits automatically."
                            )
                        }
                    } else {
                        items(customers, key = { it.id }) { cust ->
                            EasyPrintCard(
                                onClick = {
                                    editingCustomer = cust
                                    showCustomerDialog = true
                                },
                                contentPadding = PaddingValues(14.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(cust.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text(
                                            buildList {
                                                if (cust.phone.isNotBlank()) add(cust.phone)
                                                add("${cust.totalOrders} order(s)")
                                                if (cust.notes.isNotBlank()) add(cust.notes)
                                            }.joinToString(" • "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "Last visit: ${dateFmt.format(Date(cust.lastVisitMs))}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        "$currency${formatMoney(cust.totalSpent)}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    IconButton(onClick = { viewModel.deleteCustomerRecord(cust.id) }) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete customer",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showAddIncomeDialog) {
        ShopTransactionEntryDialog(
            isExpense = false,
            currencySymbol = currency,
            onSave = { type, category, colorMode, payment, amount, custName, custPhone, pages, notes ->
                viewModel.addShopTransaction(type, category, colorMode, payment, amount, custName, custPhone, pages, notes)
                showAddIncomeDialog = false
            },
            onDismiss = { showAddIncomeDialog = false }
        )
    }

    if (showAddExpenseDialog) {
        ShopTransactionEntryDialog(
            isExpense = true,
            currencySymbol = currency,
            onSave = { type, category, colorMode, payment, amount, custName, custPhone, pages, notes ->
                viewModel.addShopTransaction(type, category, colorMode, payment, amount, custName, custPhone, pages, notes)
                showAddExpenseDialog = false
            },
            onDismiss = { showAddExpenseDialog = false }
        )
    }

    if (showCustomerDialog) {
        CustomerRecordDialog(
            existing = editingCustomer,
            onSave = { name, phone, notes ->
                viewModel.saveCustomerRecord(name, phone, notes, existingId = editingCustomer?.id ?: 0L)
                showCustomerDialog = false
                editingCustomer = null
            },
            onDismiss = {
                showCustomerDialog = false
                editingCustomer = null
            }
        )
    }
}

@Composable
private fun ShopIncomeHeroCard(
    summary: ShopIncomeSummary,
    currency: String,
    onAddIncome: () -> Unit,
    onAddExpense: () -> Unit
) {
    EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "${summary.period.label} Net Profit",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "$currency${formatMoney(summary.netProfit)}",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (summary.netProfit >= 0.0) StatusGreen else StatusRed,
                        modifier = Modifier.testTag("shop_net_profit_text")
                    )
                }
                StatusPillBadge(
                    text = "${summary.customerCount} Customers",
                    dotColor = MaterialTheme.colorScheme.primary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShopStatBox("Total Income", "$currency${formatMoney(summary.totalIncome)}", StatusGreen, Modifier.weight(1f))
                ShopStatBox("Expenses", "$currency${formatMoney(summary.totalExpenses)}", StatusRed, Modifier.weight(1f))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShopStatBox("Cash Received", "$currency${formatMoney(summary.cashReceived)}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                ShopStatBox("UPI Received", "$currency${formatMoney(summary.upiReceived)}", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShopStatBox("Completed Orders", "${summary.completedOrders}", StatusGreen, Modifier.weight(1f))
                ShopStatBox("Pending Orders", "${summary.pendingOrders}", StatusAmber, Modifier.weight(1f))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EasyPrintPrimaryButton(
                    text = "Add Income",
                    icon = Icons.Rounded.Add,
                    onClick = onAddIncome,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("shop_add_income_button")
                )
                EasyPrintOutlinedButton(
                    text = "Add Expense",
                    icon = Icons.Rounded.RemoveCircleOutline,
                    onClick = onAddExpense,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("shop_add_expense_button")
                )
            }
        }
    }
}

@Composable
private fun ShopCategoryBreakdownCard(
    summary: ShopIncomeSummary,
    currency: String
) {
    EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "${summary.period.label} Income Breakdown",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            BreakdownRow("Printing Income", "$currency${formatMoney(summary.printingIncome)}")
            BreakdownRow("Photocopy / Xerox Income", "$currency${formatMoney(summary.photocopyIncome)}")
            BreakdownRow("Colour Printing Income", "$currency${formatMoney(summary.colorPrintIncome)}")
            BreakdownRow("Black & White Printing Income", "$currency${formatMoney(summary.bwPrintIncome)}")
            BreakdownRow("Other Income (Lamination / Misc)", "$currency${formatMoney(summary.otherIncome)}")
        }
    }
}

@Composable
private fun BreakdownRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ShopStatBox(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ShopQuickShortcutChip(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(18.dp))
            Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun formatMoney(v: Double): String {
    val rounded = kotlin.math.round(v * 100.0) / 100.0
    return if (rounded == kotlin.math.floor(rounded)) {
        rounded.toLong().toString()
    } else {
        "%.2f".format(Locale.US, rounded)
    }
}

private fun formatCategoryLabel(raw: String): String = when (raw.uppercase(Locale.US)) {
    "BW_PRINT" -> "B&W Printing"
    "COLOR_PRINT" -> "Colour Printing"
    "PHOTOCOPY" -> "Photocopy / Xerox"
    "PASSPORT" -> "Passport Photo"
    "PRINTING" -> "Printing"
    "LAMINATION" -> "Lamination"
    "PAPER_INK" -> "Paper & Ink"
    "RENT_UTILITY" -> "Rent & Utilities"
    "MAINTENANCE" -> "Maintenance"
    else -> "Other"
}
