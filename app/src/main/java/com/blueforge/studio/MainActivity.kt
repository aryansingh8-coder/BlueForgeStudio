package com.blueforge.studio

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import com.blueforge.studio.ui.BlueForgeTheme
import com.blueforge.studio.ui.StudioScreen
import com.blueforge.studio.viewmodel.StudioViewModel

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: StudioViewModel

    private val openPdfLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.openPrimaryPdf(uri)
    }

    private val comparePdfLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.openComparePdf(uri)
    }

    private val savePdfLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) viewModel.saveAnnotatedPdfToUri(uri)
    }

    private val exportCsvLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) viewModel.exportTakeoffCsvToUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel = StudioViewModel(applicationContext)

        // Handle "Open With BlueForge Studio" from Files / WhatsApp
        if (intent?.action == Intent.ACTION_VIEW && intent.data != null) {
            viewModel.openPrimaryPdf(intent.data!!)
        }

        setContent {
            BlueForgeTheme {
                StudioScreen(
                    viewModel = viewModel,
                    onRequestOpenPdf = { openPdfLauncher.launch(arrayOf("application/pdf")) },
                    onRequestComparePdf = { comparePdfLauncher.launch(arrayOf("application/pdf")) },
                    onRequestSavePdf = {
                        val base = (viewModel.state.value.fileName ?: "Blueprint").removeSuffix(".pdf")
                        savePdfLauncher.launch("${base}_BlueForge.pdf")
                    },
                    onRequestExportCsv = {
                        val base = (viewModel.state.value.fileName ?: "Blueprint").removeSuffix(".pdf")
                        exportCsvLauncher.launch("${base}_Takeoff.csv")
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        viewModel.dispose()
    }
}
