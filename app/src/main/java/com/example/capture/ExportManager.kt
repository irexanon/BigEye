package com.example.capture

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.data.local.ConnectionEventEntity
import com.example.data.local.TrafficFlowEntity
import com.example.ui.common.buildCsvExport
import com.example.ui.common.buildHarJson
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ExportFormat(val label: String, val extension: String, val mimeType: String) {
    PCAPNG("PCAPNG", "pcapng", "application/octet-stream"),
    HAR("HAR", "har", "application/json"),
    CSV("CSV", "csv", "text/csv"),
}

object ExportManager {

    private fun exportDir(context: Context): File = File(context.cacheDir, "exports").apply { mkdirs() }

    private fun stamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun writeExportFile(
        context: Context,
        format: ExportFormat,
        flows: List<TrafficFlowEntity>,
        connections: List<ConnectionEventEntity>,
        livePcapFile: File? = null,
    ): File {
        val file = File(exportDir(context), "bigeye_${stamp()}.${format.extension}")
        when (format) {
            ExportFormat.PCAPNG -> {
                if (livePcapFile != null && livePcapFile.exists() && livePcapFile.length() > 32L) {
                    livePcapFile.copyTo(file, overwrite = true)
                } else {
                    file.outputStream().use { out ->
                        PcapngWriter.write(out, flows, connections)
                    }
                }
            }
            ExportFormat.HAR -> {
                file.writeText(buildHarJson(flows))
            }
            ExportFormat.CSV -> {
                file.writeText(buildCsvExport(flows, connections))
            }
        }
        return file
    }

    fun writeDiagnosticLog(context: Context, content: String): File {
        val file = File(exportDir(context), "bigeye_diagnostics_${stamp()}.txt")
        file.writeText(content)
        return file
    }

    fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
