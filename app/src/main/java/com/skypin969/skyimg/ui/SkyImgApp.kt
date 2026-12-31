package com.skypin969.skyimg.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.item
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Partitions offered by FLASH FILE IMG in Sky Flasher, in the same order. */
private val PARTITIONS = listOf("boot", "init_boot", "vendor_boot")
private const val OTHER_PARTITION = "Other partition"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkyImgApp() {
    MaterialTheme {
        Scaffold(
            topBar = { TopAppBar(title = { Text("Sky Img") }) }
        ) { innerPadding ->
            ChoosePartitionScreen(
                deviceConnected = false,
                modifier = Modifier.padding(innerPadding)
            )
        }
    }
}

@Composable
private fun ChoosePartitionScreen(deviceConnected: Boolean, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Choose partition",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            StatusChip(connected = deviceConnected)
        }
        HorizontalDivider()
        LazyColumn {
            items(PARTITIONS) { name ->
                PartitionRow(name = name)
            }
            item {
                PartitionRow(name = OTHER_PARTITION)
            }
        }
    }
}

@Composable
private fun PartitionRow(name: String) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable {
                    // Choosing a file and flashing are added in later stages.
                }
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = name, style = MaterialTheme.typography.bodyLarge)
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
private fun StatusChip(connected: Boolean) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (connected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text = if (connected) "Device connected" else "No device",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}
