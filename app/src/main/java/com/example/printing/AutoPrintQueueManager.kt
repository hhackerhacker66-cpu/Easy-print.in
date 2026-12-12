package com.example.printing

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrintPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong

enum class QueueItemStatus {
    QUEUED,
    PRINTING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class QueuedPrintItem(
    val id: Long,
    val documentName: String,
    val filePath: String,
    val mimeType: String,
    val printer: DiscoveredPrinter,
    val options: PrintJobOptions,
    val pageCount: Int,
    val status: QueueItemStatus = QueueItemStatus.QUEUED,
    val statusNote: String = "Waiting in queue",
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Multi-document Auto Print Queue Manager with Pause/Resume, Cancel, Retry,
 * automatic PDF/Image page counting, and real-time sequential execution.
 */
class AutoPrintQueueManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val executeSinglePrint: suspend (
        printer: DiscoveredPrinter,
        file: File,
        documentName: String,
        mimeType: String,
        options: PrintJobOptions,
        pageCount: Int
    ) -> PrintPhase
) {
    private val idCounter = AtomicLong(1L)
    private val _queueItems = MutableStateFlow<List<QueuedPrintItem>>(emptyList())
    val queueItems: StateFlow<List<QueuedPrintItem>> = _queueItems.asStateFlow()

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private var processorJob: Job? = null

    suspend fun countDocumentPages(file: File, mimeType: String): Int = withContext(Dispatchers.IO) {
        val isPdf = mimeType.contains("pdf", ignoreCase = true) ||
            file.extension.equals("pdf", ignoreCase = true)
        if (!isPdf || !file.exists()) return@withContext 1
        runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer -> renderer.pageCount.coerceAtLeast(1) }
            }
        }.getOrDefault(1)
    }

    fun enqueueDocuments(
        files: List<File>,
        printer: DiscoveredPrinter,
        options: PrintJobOptions,
        mimeResolver: (String) -> String,
        onEnqueued: (Int) -> Unit = {}
    ) {
        if (files.isEmpty()) return
        scope.launch {
            val newItems = files.mapNotNull { file ->
                if (!file.exists()) return@mapNotNull null
                val mime = mimeResolver(file.name)
                val pages = countDocumentPages(file, mime)
                QueuedPrintItem(
                    id = idCounter.getAndIncrement(),
                    documentName = file.name,
                    filePath = file.absolutePath,
                    mimeType = mime,
                    printer = printer,
                    options = options,
                    pageCount = pages,
                    status = QueueItemStatus.QUEUED,
                    statusNote = "$pages pg • ${options.copies}× • ${printer.name}"
                )
            }
            if (newItems.isNotEmpty()) {
                _queueItems.update { it + newItems }
                onEnqueued(newItems.size)
                ensureProcessorRunning()
            }
        }
    }

    fun pauseQueue() {
        _isPaused.value = true
    }

    fun resumeQueue() {
        _isPaused.value = false
        ensureProcessorRunning()
    }

    fun cancelItem(itemId: Long) {
        _queueItems.update { list ->
            list.map { item ->
                if (item.id == itemId && item.status == QueueItemStatus.QUEUED) {
                    item.copy(status = QueueItemStatus.CANCELLED, statusNote = "Cancelled from queue")
                } else item
            }
        }
    }

    fun retryItem(itemId: Long) {
        _queueItems.update { list ->
            list.map { item ->
                if (item.id == itemId && item.status in listOf(QueueItemStatus.FAILED, QueueItemStatus.CANCELLED)) {
                    item.copy(status = QueueItemStatus.QUEUED, statusNote = "Queued for retry")
                } else item
            }
        }
        ensureProcessorRunning()
    }

    fun clearFinished() {
        _queueItems.update { list ->
            list.filter { it.status == QueueItemStatus.QUEUED || it.status == QueueItemStatus.PRINTING }
        }
    }

    private fun ensureProcessorRunning() {
        if (processorJob?.isActive == true) return
        processorJob = scope.launch {
            while (true) {
                if (_isPaused.value) {
                    delay(400)
                    continue
                }
                val next = _queueItems.value.firstOrNull { it.status == QueueItemStatus.QUEUED }
                    ?: break
                _queueItems.update { list ->
                    list.map {
                        if (it.id == next.id) it.copy(status = QueueItemStatus.PRINTING, statusNote = "Printing on ${next.printer.name}...")
                        else it
                    }
                }
                PrintNotificationHelper.notifyPrintStatus(
                    context = context,
                    notificationId = (2000 + (next.id % 500)).toInt(),
                    title = "Printing Started",
                    body = "${next.documentName} (${next.pageCount} pg) → ${next.printer.name}"
                )

                val phase = executeSinglePrint(
                    next.printer,
                    File(next.filePath),
                    next.documentName,
                    next.mimeType,
                    next.options,
                    next.pageCount
                )

                val (finalStatus, note) = when (phase) {
                    PrintPhase.COMPLETED -> QueueItemStatus.COMPLETED to "Completed on ${next.printer.name}"
                    PrintPhase.SENT_TO_PRINTER -> QueueItemStatus.COMPLETED to "Sent 100% to ${next.printer.name}"
                    PrintPhase.CANCELLED -> QueueItemStatus.CANCELLED to "Cancelled"
                    else -> QueueItemStatus.FAILED to "Failed — tap Retry"
                }

                _queueItems.update { list ->
                    list.map {
                        if (it.id == next.id) it.copy(status = finalStatus, statusNote = note) else it
                    }
                }
            }
        }
    }
}
