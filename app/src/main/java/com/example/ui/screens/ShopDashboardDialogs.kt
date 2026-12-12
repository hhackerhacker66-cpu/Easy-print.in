package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.CustomerRecordEntity
import com.example.ui.components.EasyPrintPrimaryButton

@Composable
fun ShopTransactionEntryDialog(
    isExpense: Boolean,
    currencySymbol: String,
    onSave: (
        type: String,
        category: String,
        colorMode: String,
        paymentMethod: String,
        amount: Double,
        customerName: String,
        customerPhone: String,
        pages: Int,
        notes: String
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val incomeCategories = listOf(
        "BW_PRINT" to "B&W Print",
        "COLOR_PRINT" to "Colour Print",
        "PHOTOCOPY" to "Photocopy",
        "PASSPORT" to "Passport",
        "PRINTING" to "Printing",
        "LAMINATION" to "Lamination",
        "OTHER" to "Other"
    )
    val expenseCategories = listOf(
        "PAPER_INK" to "Paper / Ink",
        "RENT_UTILITY" to "Rent / Power",
        "MAINTENANCE" to "Maintenance",
        "OTHER" to "Other"
    )
    val categories = if (isExpense) expenseCategories else incomeCategories

    var selectedCategory by remember(isExpense) { mutableStateOf(categories.first().first) }
    var paymentMethod by remember { mutableStateOf("CASH") }
    var amountText by remember { mutableStateOf("") }
    var customerName by remember { mutableStateOf("") }
    var customerPhone by remember { mutableStateOf("") }
    var pagesText by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    val parsedAmount = amountText.toDoubleOrNull() ?: 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isExpense) "Add Shop Expense" else "Add Shop Income") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Category", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    categories.forEach { (key, label) ->
                        FilterChip(
                            selected = selectedCategory == key,
                            onClick = { selectedCategory = key },
                            label = { Text(label) }
                        )
                    }
                }

                if (!isExpense) {
                    Text("Payment Method", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("CASH" to "Cash", "UPI" to "UPI", "CARD" to "Card").forEach { (key, label) ->
                            FilterChip(
                                selected = paymentMethod == key,
                                onClick = { paymentMethod = key },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter { ch -> ch.isDigit() || ch == '.' }.take(9) },
                    label = { Text("Amount ($currencySymbol)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shop_tx_amount_input")
                )

                if (!isExpense) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customerName,
                            onValueChange = { customerName = it.take(40) },
                            label = { Text("Customer (Optional)") },
                            singleLine = true,
                            modifier = Modifier.weight(1.2f)
                        )
                        OutlinedTextField(
                            value = pagesText,
                            onValueChange = { pagesText = it.filter { ch -> ch.isDigit() }.take(4) },
                            label = { Text("Pages") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(0.7f)
                        )
                    }
                    OutlinedTextField(
                        value = customerPhone,
                        onValueChange = { customerPhone = it.filter { ch -> ch.isDigit() || ch == '+' || ch == ' ' }.take(16) },
                        label = { Text("Phone (Optional)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(80) },
                    label = { Text("Notes (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            EasyPrintPrimaryButton(
                text = if (isExpense) "Save Expense" else "Save Income",
                enabled = parsedAmount > 0.0,
                onClick = {
                    val colorMode = when (selectedCategory) {
                        "COLOR_PRINT", "PASSPORT" -> "COLOR"
                        "BW_PRINT" -> "BW"
                        else -> "NONE"
                    }
                    onSave(
                        if (isExpense) "EXPENSE" else "INCOME",
                        selectedCategory,
                        colorMode,
                        if (isExpense) "CASH" else paymentMethod,
                        parsedAmount,
                        customerName,
                        customerPhone,
                        pagesText.toIntOrNull() ?: 0,
                        notes
                    )
                },
                modifier = Modifier.testTag("shop_tx_save_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun CustomerRecordDialog(
    existing: CustomerRecordEntity?,
    onSave: (name: String, phone: String, notes: String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var phone by remember(existing) { mutableStateOf(existing?.phone.orEmpty()) }
    var notes by remember(existing) { mutableStateOf(existing?.notes.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add Customer" else "Edit Customer") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text("Customer Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it.filter { ch -> ch.isDigit() || ch == '+' || ch == ' ' }.take(16) },
                    label = { Text("Phone Number") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it.take(100) },
                    label = { Text("Notes / Preferences") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            EasyPrintPrimaryButton(
                text = "Save Customer",
                enabled = name.trim().isNotEmpty(),
                onClick = { onSave(name.trim(), phone.trim(), notes.trim()) }
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
