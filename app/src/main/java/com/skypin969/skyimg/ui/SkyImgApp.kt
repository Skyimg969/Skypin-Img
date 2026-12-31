package com.skypin969.skyimg.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.skypin969.skyimg.R
import com.skypin969.skyimg.fastboot.FastbootAction
import com.skypin969.skyimg.fastboot.FastbootLink
import com.skypin969.skyimg.fastboot.USB_PERMISSION_ACTION
import com.skypin969.skyimg.fastboot.command
import com.skypin969.skyimg.fastboot.findFastbootDevice
import com.skypin969.skyimg.fastboot.requestUsbPermission
import com.skypin969.skyimg.storage.ImageFile
import com.skypin969.skyimg.storage.allFilesAccessIntent
import com.skypin969.skyimg.storage.findImages
import com.skypin969.skyimg.storage.hasAllFilesAccess
import com.skypin969.skyimg.storage.sharedStorageRoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Partitions offered by FLASH FILE IMG in Sky Flasher, in the same order. */
private val PARTITIONS = listOf("boot", "init_boot", "vendor_boot")

/** Green for OKAY and connected lines, the same as the approved mockup. */
private val SuccessGreen = Color(0xFF2E7D32)

/** Neutral colors from the approved mockup: black, grey and white, instead of the default purple. */
private val SkyImgColors = lightColorScheme(
    primary = Color.Black,
    onPrimary = Color.White,
    background = Color.White,
    onBackground = Color.Black,
    surface = Color.White,
    onSurface = Color.Black,
    surfaceVariant = Color(0xFFEFEFEF),
    onSurfaceVariant = Color(0xFF666666),
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    outline = Color(0xFFBDBDBD),
    outlineVariant = Color(0xFFE0E0E0),
    error = Color(0xFFB3261E)
)

/** Screens of the FLASH FILE IMG flow. */
private sealed interface Screen {
    data object FileAccess : Screen
    data object Partition : Screen
    data class Files(val partition: String) : Screen
    data class Confirm(val partition: String, val image: ImageFile) : Screen
    data class WaitFastboot(val action: FastbootAction) : Screen
}

/** Where the device step is, as shown under the title. */
private enum class DeviceStatus { Searching, AwaitingPermission, PermissionDenied, Connected }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkyImgApp() {
    MaterialTheme(colorScheme = SkyImgColors) {
        var screen by remember {
            mutableStateOf<Screen>(if (hasAllFilesAccess()) Screen.Partition else Screen.FileAccess)
        }
        var askedForAccess by remember { mutableStateOf(false) }
        var accessRefused by remember { mutableStateOf(false) }
        var showOtherDialog by remember { mutableStateOf(false) }
        val context = LocalContext.current
        val activity = context as? Activity

        // Back from the Android settings page: continue if access is on,
        // otherwise say that it is still off.
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME && screen == Screen.FileAccess) {
                    if (hasAllFilesAccess()) {
                        screen = Screen.Partition
                    } else if (askedForAccess) {
                        accessRefused = true
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        Scaffold(
            topBar = { TopAppBar(title = { Text("Sky Img") }) }
        ) { innerPadding ->
            val modifier = Modifier.padding(innerPadding)
            when (val current = screen) {
                Screen.FileAccess -> FileAccessScreen(
                    modifier = modifier,
                    refused = accessRefused,
                    onOpenSettings = {
                        askedForAccess = true
                        activity?.startActivity(allFilesAccessIntent(context))
                    }
                )
                Screen.Partition -> PartitionScreen(
                    modifier = modifier,
                    onPartition = { name -> screen = Screen.Files(name) },
                    onOtherPartition = { showOtherDialog = true },
                    onSlotAction = { action -> screen = Screen.WaitFastboot(action) },
                    onBack = { activity?.finish() }
                )
                is Screen.Files -> FilesScreen(
                    modifier = modifier,
                    onFile = { file -> screen = Screen.Confirm(current.partition, file) },
                    onBack = { screen = Screen.Partition }
                )
                is Screen.Confirm -> ConfirmScreen(
                    modifier = modifier,
                    partition = current.partition,
                    image = current.image,
                    onCancel = { screen = Screen.Files(current.partition) },
                    onFlash = {
                        screen = Screen.WaitFastboot(FastbootAction.Flash(current.partition, current.image.file))
                    }
                )
                is Screen.WaitFastboot -> WaitFastbootScreen(
                    modifier = modifier,
                    action = current.action,
                    onFlashAnother = { screen = Screen.Partition },
                    onReboot = { screen = Screen.WaitFastboot(FastbootAction.Reboot) },
                    onRebootBootloader = { screen = Screen.WaitFastboot(FastbootAction.RebootBootloader) },
                    onBack = { screen = Screen.Partition }
                )
            }
        }

        if (showOtherDialog) {
            var partitionName by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showOtherDialog = false },
                modifier = Modifier.width(320.dp),
                shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                title = {
                    Text(
                        text = "Partition name",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Medium
                    )
                },
                text = {
                    OutlinedTextField(
                        value = partitionName,
                        onValueChange = { partitionName = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        placeholder = { Text("Type the partition name") },
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true
                    )
                },
                confirmButton = {
                    OutlinedButton(
                        shape = RoundedCornerShape(12.dp),
                        onClick = {
                            val typed = partitionName.trim()
                            showOtherDialog = false
                            // An empty name keeps the partition menu open.
                            if (typed.isNotEmpty()) screen = Screen.Files(typed)
                        }
                    ) {
                        Text("OK")
                    }
                },
                dismissButton = {
                    OutlinedButton(
                        shape = RoundedCornerShape(12.dp),
                        onClick = { showOtherDialog = false }
                    ) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
private fun FileAccessScreen(
    modifier: Modifier,
    refused: Boolean,
    onOpenSettings: () -> Unit
) {
    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 24.dp)) {
        Text(
            text = "File access needed",
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(modifier = Modifier.height(12.dp))
        if (refused) {
            Text(
                text = "Permission is still off, so Sky Img cannot find .img files yet.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.error
            )
        } else {
            Text(
                text = "Sky Img finds .img files in your phone storage.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(20.dp))
            StepRow(number = 1, text = "Tap Open settings.")
            Spacer(modifier = Modifier.height(12.dp))
            StepRow(number = 2, text = "Turn on Allow access to all files for Sky Img.")
            Spacer(modifier = Modifier.height(12.dp))
            StepRow(number = 3, text = "Come back to the app.")
        }
        Spacer(modifier = Modifier.height(24.dp))
        OutlinedButton(
            onClick = onOpenSettings,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
        ) {
            Text("Open settings")
        }
    }
}

@Composable
private fun StepRow(number: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(text = text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp)
    )
}

@Composable
private fun PartitionScreen(
    modifier: Modifier,
    onPartition: (String) -> Unit,
    onOtherPartition: () -> Unit,
    onSlotAction: (FastbootAction) -> Unit,
    onBack: () -> Unit
) {
    Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        SectionLabel("Partition")
        PARTITIONS.forEach { name ->
            ListRow(label = name) { onPartition(name) }
        }
        ListRow(label = "Other partition", onClick = onOtherPartition)
        SectionLabel("Slot")
        ListRow(label = "Switch to slot a") { onSlotAction(FastbootAction.SetSlot("a")) }
        ListRow(label = "Switch to slot b") { onSlotAction(FastbootAction.SetSlot("b")) }
        ListRow(label = "Check current slot") { onSlotAction(FastbootAction.CheckSlot) }
        Spacer(modifier = Modifier.height(16.dp))
        BackButton(onClick = onBack)
    }
}

@Composable
private fun FilesScreen(
    modifier: Modifier,
    onFile: (ImageFile) -> Unit,
    onBack: () -> Unit
) {
    // Same search as Sky Flasher: .img in the shared storage root and one folder below it.
    val imageFiles = remember { findImages(sharedStorageRoot()) }
    Column(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (imageFiles.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_folder),
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "No .img files found",
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Please download or transfer an image there.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                SectionLabel(
                    if (imageFiles.size == 1) "1 .img file found" else "${imageFiles.size} .img files found"
                )
                imageFiles.forEach { file ->
                    ListRow(label = file.name, detail = file.folder) { onFile(file) }
                }
            }
        }
        BackButton(onClick = onBack)
    }
}

@Composable
private fun WaitFastbootScreen(
    modifier: Modifier,
    action: FastbootAction,
    onFlashAnother: () -> Unit,
    onReboot: () -> Unit,
    onRebootBootloader: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val usb = remember { context.getSystemService(Context.USB_SERVICE) as UsbManager }
    var status by remember { mutableStateOf(DeviceStatus.Searching) }
    var output by remember { mutableStateOf<List<String>>(emptyList()) }
    var permissionAnswer by remember { mutableStateOf<Boolean?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<Boolean?>(null) }

    // Android sends the answer to the USB permission request as a broadcast.
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                permissionAnswer = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(USB_PERMISSION_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { context.unregisterReceiver(receiver) }
    }

    // Looks for the phone every half second, as Sky Flasher does, then runs the action once.
    LaunchedEffect(action, attempt) {
        output = emptyList()
        result = null
        permissionAnswer = null
        while (true) {
            val device = findFastbootDevice(usb)
            if (device == null) {
                status = DeviceStatus.Searching
                delay(500)
                continue
            }
            if (!usb.hasPermission(device)) {
                status = DeviceStatus.AwaitingPermission
                permissionAnswer = null
                requestUsbPermission(context, usb, device)
                val granted = snapshotFlow { permissionAnswer }.filterNotNull().first()
                if (!granted) {
                    status = DeviceStatus.PermissionDenied
                    awaitCancellation()
                }
                continue
            }
            val link = withContext(Dispatchers.IO) { FastbootLink.open(usb, device) }
            if (link == null) {
                status = DeviceStatus.Searching
                delay(500)
                continue
            }
            status = DeviceStatus.Connected
            val lines = mutableListOf<String>()
            var ok = false
            try {
                ok = withContext(Dispatchers.IO) {
                    val flashAction = action as? FastbootAction.Flash
                    if (flashAction != null) {
                        link.flash(flashAction.partition, flashAction.image) { line -> lines.add(line) }
                    } else {
                        action.command()?.let { c -> link.run(c) { line -> lines.add(line) } } ?: false
                    }
                }
            } catch (e: Exception) {
                lines.add("FAILED (${e.message ?: "unknown error"})")
            } finally {
                link.close()
            }
            output = lines
            result = ok
            break
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Text(
                text = "Ensure you're in Fastboot mode",
                style = MaterialTheme.typography.bodyLarge
            )
            Spacer(modifier = Modifier.height(12.dp))
            when (status) {
                DeviceStatus.Searching -> Text(
                    text = "device not connected...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                DeviceStatus.AwaitingPermission -> Text(
                    text = "device found, waiting for USB permission...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                DeviceStatus.PermissionDenied -> {
                    Text(
                        text = "USB permission denied",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { attempt++ },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                    ) {
                        Text("Try again")
                    }
                }
                DeviceStatus.Connected -> Text(
                    text = "device connected",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SuccessGreen
                )
            }
            val resultText = when (action) {
                is FastbootAction.Flash -> if (result == true) "Flashing complete" else "Flashing failed"
                is FastbootAction.SetSlot -> if (result == true) "Active slot set to ${action.slot}" else "Set active slot failed"
                else -> null
            }
            if (result != null && resultText != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = resultText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (result == true) SuccessGreen else MaterialTheme.colorScheme.error
                )
            }
            if (output.isNotEmpty()) {
                Spacer(modifier = Modifier.height(16.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                        .padding(16.dp)
                ) {
                    output.forEach { line ->
                        Text(
                            text = line,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodyMedium,
                            color = when {
                                line.startsWith("OKAY") -> SuccessGreen
                                line.startsWith("FAILED") -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }
            }
            if (result != null && (action is FastbootAction.Flash || action is FastbootAction.SetSlot)) {
                Spacer(modifier = Modifier.height(16.dp))
                NextMenu(
                    onFlashAnother = onFlashAnother,
                    onReboot = onReboot,
                    onRebootBootloader = onRebootBootloader
                )
            }
        }
        BackButton(onClick = onBack)
    }
}

/** Menu shown after a flash or a slot change, as in Sky Flasher. */
@Composable
private fun NextMenu(
    onFlashAnother: () -> Unit,
    onReboot: () -> Unit,
    onRebootBootloader: () -> Unit
) {
    SectionLabel("Next")
    ListRow(label = "Flash another file", onClick = onFlashAnother)
    ListRow(label = "Reboot device", onClick = onReboot)
    ListRow(label = "Reboot to bootloader", onClick = onRebootBootloader)
}

/** Asks once more before the flash starts. This step is an addition to the Sky Flasher flow. */
@Composable
private fun ConfirmScreen(
    modifier: Modifier,
    partition: String,
    image: ImageFile,
    onCancel: () -> Unit,
    onFlash: () -> Unit
) {
    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        Text(
            text = "Flash this file?",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Partition",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(text = partition, style = MaterialTheme.typography.bodyLarge)
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "File",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(text = image.name, style = MaterialTheme.typography.bodyLarge)
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Folder",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(text = image.folder, style = MaterialTheme.typography.bodyLarge)
        Spacer(modifier = Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onCancel,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
            ) {
                Text("Cancel")
            }
            OutlinedButton(
                onClick = onFlash,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
            ) {
                Text("Flash")
            }
        }
    }
}

/** Row used by every menu list: taller, with an inset divider. */
@Composable
private fun ListRow(label: String, detail: String? = null, onClick: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = label, style = MaterialTheme.typography.bodyLarge)
                if (detail != null) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = "›",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
    }
}

@Composable
private fun BackButton(onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        Text("Back")
    }
}
