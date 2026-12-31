package com.skypin969.skyimg.ui

import android.app.Activity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/** Partitions offered by FLASH FILE IMG in Sky Flasher, in the same order. */
private val PARTITIONS = listOf("boot", "init_boot", "vendor_boot")

/**
 * Screens of the FLASH FILE IMG flow.
 * USB detection, fastboot commands and file search are not connected yet,
 * so the file list stays empty and the device steps wait.
 */
private sealed interface Screen {
    data object Partition : Screen
    data object Files : Screen
    data object WaitFastboot : Screen
    data class Log(val lines: List<String>) : Screen
    data object AfterFlash : Screen
}

/** Image files found on the phone. Empty until file search is added. */
private val IMAGE_FILES: List<String> = emptyList()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkyImgApp() {
    MaterialTheme {
        var screen by remember { mutableStateOf<Screen>(Screen.Partition) }
        var showOtherDialog by remember { mutableStateOf(false) }
        val activity = LocalContext.current as? Activity

        Scaffold(
            topBar = { TopAppBar(title = { Text("Sky Img") }) }
        ) { innerPadding ->
            val modifier = Modifier.padding(innerPadding)
            when (val current = screen) {
                Screen.Partition -> PartitionScreen(
                    modifier = modifier,
                    onPartition = { screen = Screen.Files },
                    onOtherPartition = { showOtherDialog = true },
                    onSlotAction = { screen = Screen.WaitFastboot },
                    onBack = { activity?.finish() }
                )
                Screen.Files -> FilesScreen(
                    modifier = modifier,
                    imageFiles = IMAGE_FILES,
                    onFile = { screen = Screen.WaitFastboot },
                    onBack = { screen = Screen.Partition }
                )
                Screen.WaitFastboot -> WaitFastbootScreen(
                    modifier = modifier,
                    onBack = { screen = Screen.Partition }
                )
                is Screen.Log -> LogScreen(
                    modifier = modifier,
                    lines = current.lines,
                    onBack = { screen = Screen.Partition }
                )
                Screen.AfterFlash -> AfterFlashScreen(
                    modifier = modifier,
                    onFlashAnother = { screen = Screen.Partition },
                    onReboot = { screen = Screen.WaitFastboot },
                    onRebootBootloader = { screen = Screen.WaitFastboot },
                    onBack = { screen = Screen.Partition }
                )
            }
        }

        if (showOtherDialog) {
            var partitionName by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showOtherDialog = false },
                title = { Text("Partition name") },
                text = {
                    OutlinedTextField(
                        value = partitionName,
                        onValueChange = { partitionName = it },
                        singleLine = true
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val typed = partitionName.trim()
                        showOtherDialog = false
                        // An empty name keeps the partition menu open, as in Sky Flasher.
                        if (typed.isNotEmpty()) screen = Screen.Files
                    }) {
                        Text("OK")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showOtherDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
private fun PartitionScreen(
    modifier: Modifier,
    onPartition: (String) -> Unit,
    onOtherPartition: () -> Unit,
    onSlotAction: () -> Unit,
    onBack: () -> Unit
) {
    Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PARTITIONS.forEach { name ->
            MenuRow(label = name) { onPartition(name) }
        }
        MenuRow(label = "Other partition", onClick = onOtherPartition)
        Spacer(modifier = Modifier.height(12.dp))
        MenuRow(label = "Switch to slot a", onClick = onSlotAction)
        MenuRow(label = "Switch to slot b", onClick = onSlotAction)
        MenuRow(label = "Check current slot", onClick = onSlotAction)
        Spacer(modifier = Modifier.height(12.dp))
        BackButton(onClick = onBack)
    }
}

@Composable
private fun FilesScreen(
    modifier: Modifier,
    imageFiles: List<String>,
    onFile: (String) -> Unit,
    onBack: () -> Unit
) {
    Column(modifier = modifier.fillMaxSize()) {
        if (imageFiles.isEmpty()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "No .img files found",
                    style = MaterialTheme.typography.bodyLarge
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Please download or transfer an image there.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            imageFiles.forEach { file ->
                MenuRow(label = file) { onFile(file) }
            }
        }
        Spacer(modifier = Modifier.weight(1f))
        BackButton(onClick = onBack)
    }
}

@Composable
private fun WaitFastbootScreen(modifier: Modifier, onBack: () -> Unit) {
    Column(modifier = modifier.fillMaxSize()) {
        Text(
            text = "Ensure you're in Fastboot mode",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(16.dp)
        )
        Spacer(modifier = Modifier.weight(1f))
        BackButton(onClick = onBack)
    }
}

@Composable
private fun LogScreen(modifier: Modifier, lines: List<String>, onBack: () -> Unit) {
    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            lines.forEach { line ->
                Text(
                    text = line,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        BackButton(onClick = onBack)
    }
}

@Composable
private fun AfterFlashScreen(
    modifier: Modifier,
    onFlashAnother: () -> Unit,
    onReboot: () -> Unit,
    onRebootBootloader: () -> Unit,
    onBack: () -> Unit
) {
    Column(modifier = modifier.fillMaxSize()) {
        MenuRow(label = "Flash another file", onClick = onFlashAnother)
        MenuRow(label = "Reboot device", onClick = onReboot)
        MenuRow(label = "Reboot to bootloader", onClick = onRebootBootloader)
        Spacer(modifier = Modifier.weight(1f))
        BackButton(onClick = onBack)
    }
}

@Composable
private fun MenuRow(label: String, onClick: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = "›",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        HorizontalDivider()
    }
}

@Composable
private fun BackButton(onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        Text("Back")
    }
}
