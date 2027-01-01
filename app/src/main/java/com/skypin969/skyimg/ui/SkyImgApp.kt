package com.skypin969.skyimg.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import com.skypin969.skyimg.storage.formatSize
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

/** Short notes under each partition name, from the approved mockup. */
private val PARTITION_NOTES = mapOf(
    "boot" to "Kernel and ramdisk",
    "init_boot" to "Generic ramdisk",
    "vendor_boot" to "Vendor ramdisk"
)

/** Green for OKAY and connected lines, the same as the approved mockup. */
private val SuccessGreen = Color(0xFF2E7D32)

/** Navy from the app icon: the main buttons and the icon tiles. */
private val Navy = Color(0xFF0C447C)

/** Blue ring from the app icon. */
private val Blue = Color(0xFF378ADD)

/** Light blue behind the warning text in the flash popup. */
private val CalloutBackground = Color(0xFFE6F1FB)

/** Neutral colors from the approved mockup: black, grey and white, with navy for the main actions. */
private val SkyImgColors = lightColorScheme(
    primary = Navy,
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

        Scaffold { innerPadding ->
            Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                AppHeader()
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (val current = screen) {
                        Screen.FileAccess -> FileAccessScreen(
                            modifier = Modifier,
                            refused = accessRefused,
                            onOpenSettings = {
                                askedForAccess = true
                                activity?.startActivity(allFilesAccessIntent(context))
                            }
                        )
                        Screen.Partition -> PartitionScreen(
                            modifier = Modifier,
                            onPartition = { name -> screen = Screen.Files(name) },
                            onOtherPartition = { showOtherDialog = true },
                            onSlotAction = { action -> screen = Screen.WaitFastboot(action) },
                            onBack = { activity?.finish() }
                        )
                        is Screen.Files -> FilesScreen(
                            modifier = Modifier,
                            onFile = { file -> screen = Screen.Confirm(current.partition, file) },
                            onBack = { screen = Screen.Partition }
                        )
                        is Screen.Confirm -> {
                            // The file list stays behind the popup, as in the mockup.
                            FilesScreen(
                                modifier = Modifier,
                                onFile = {},
                                onBack = { screen = Screen.Partition }
                            )
                            ConfirmPopup(
                                partition = current.partition,
                                image = current.image,
                                onCancel = { screen = Screen.Files(current.partition) },
                                onFlash = {
                                    screen = Screen.WaitFastboot(FastbootAction.Flash(current.partition, current.image.file))
                                }
                            )
                        }
                        is Screen.WaitFastboot -> WaitFastbootScreen(
                            modifier = Modifier,
                            action = current.action,
                            onFlashAnother = { screen = Screen.Partition },
                            onReboot = { screen = Screen.WaitFastboot(FastbootAction.Reboot) },
                            onRebootBootloader = { screen = Screen.WaitFastboot(FastbootAction.RebootBootloader) },
                            onBack = { screen = Screen.Partition }
                        )
                    }
                }
            }
        }

        if (showOtherDialog) {
            OtherPartitionPopup(
                onDismiss = { showOtherDialog = false },
                onContinue = { typed ->
                    showOtherDialog = false
                    screen = Screen.Files(typed)
                }
            )
        }
    }
}

/** Header with the optical disc and the app name, as in the mockup. */
@Composable
private fun AppHeader() {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_sky_disc),
                contentDescription = null,
                modifier = Modifier.size(26.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "Sky Img",
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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

/** Screen title and the short line under it, as in the mockup. */
@Composable
private fun ScreenTitle(title: String, subtitle: String) {
    Column {
        Text(
            text = title,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = subtitle,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(18.dp))
    }
}

/** Scrolling body of a screen, above the Back button. */
@Composable
private fun ColumnScope.ScreenBody(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .weight(1f)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 18.dp),
        content = content
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp)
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
    Column(modifier = modifier.fillMaxSize()) {
        ScreenBody {
            ScreenTitle(title = "Choose partition", subtitle = "Pick the partition to flash.")
            SectionLabel("Partition")
            MenuCard {
                PARTITIONS.forEachIndexed { index, name ->
                    MenuRow(
                        name = name,
                        description = PARTITION_NOTES[name],
                        showDivider = index > 0
                    ) { onPartition(name) }
                }
                MenuRow(
                    name = "Other partition",
                    description = "Type a partition name",
                    showDivider = true,
                    onClick = onOtherPartition
                )
            }
            SectionLabel("Slot")
            MenuCard {
                MenuRow(name = "Switch to slot a", description = "Make slot a the active slot") {
                    onSlotAction(FastbootAction.SetSlot("a"))
                }
                MenuRow(name = "Switch to slot b", description = "Make slot b the active slot", showDivider = true) {
                    onSlotAction(FastbootAction.SetSlot("b"))
                }
                MenuRow(name = "Check current slot", description = "Show the slot in use now", showDivider = true) {
                    onSlotAction(FastbootAction.CheckSlot)
                }
            }
        }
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
        ScreenBody {
            ScreenTitle(title = "Choose file", subtitle = "Files in your phone storage.")
            if (imageFiles.isEmpty()) {
                EmptyFilesPanel()
            } else {
                MenuCard {
                    imageFiles.forEachIndexed { index, file ->
                        MenuRow(
                            name = file.name,
                            description = file.folder,
                            meta = formatSize(file.sizeBytes),
                            showDivider = index > 0,
                            chevron = false
                        ) { onFile(file) }
                    }
                }
            }
        }
        BackButton(onClick = onBack)
    }
}

/** Dashed panel shown when no .img file is found, as in the mockup. */
@Composable
private fun EmptyFilesPanel() {
    val borderColor = MaterialTheme.colorScheme.outline
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                drawRoundRect(
                    color = borderColor,
                    cornerRadius = CornerRadius(14.dp.toPx()),
                    style = Stroke(
                        width = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                    )
                )
            }
            .padding(horizontal = 20.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        NavyTile(iconRes = R.drawable.ic_file_off, tile = 56.dp, iconSize = 26.dp)
        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = "No .img files found",
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Copy an .img file into the Download folder, then come back to this screen.",
            fontSize = 13.sp,
            lineHeight = 21.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 240.dp)
        )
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
        ScreenBody {
            if (result == true && action is FastbootAction.Flash) {
                FlashedBlock()
            } else {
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
            }
            if (output.isNotEmpty()) {
                Spacer(modifier = Modifier.height(16.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    output.forEach { line ->
                        Text(
                            text = line,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 20.sp,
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

/** Check mark on a navy disc with a blue ring, shown when the flash succeeds. */
@Composable
private fun FlashedBlock() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.size(78.dp), contentAlignment = Alignment.Center) {
            Box(modifier = Modifier.size(78.dp).border(3.dp, Blue, CircleShape)) {}
            Box(
                modifier = Modifier.size(64.dp).background(Navy, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.size(30.dp),
                    tint = Color.White
                )
            }
        }
        Spacer(modifier = Modifier.height(22.dp))
        Text(
            text = "Flashing complete",
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = SuccessGreen
        )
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
    MenuCard {
        MenuRow(name = "Flash another file", onClick = onFlashAnother)
        MenuRow(name = "Reboot device", showDivider = true, onClick = onReboot)
        MenuRow(name = "Reboot to bootloader", showDivider = true, onClick = onRebootBootloader)
    }
}

/** Popup asked once more before the flash starts. This step is an addition to the Sky Flasher flow. */
@Composable
private fun ConfirmPopup(
    partition: String,
    image: ImageFile,
    onCancel: () -> Unit,
    onFlash: () -> Unit
) {
    PopupCard(
        onDismiss = onCancel,
        title = "Flash ${image.name} to partition $partition on this phone?",
        icon = { NavyTile(iconRes = R.drawable.ic_alert_triangle, tile = 56.dp, iconSize = 26.dp) },
        content = {
            Text(
                text = "On A/B phones the file goes to the active slot, for example ${partition}_a on slot A.",
                fontSize = 14.sp,
                lineHeight = 21.sp,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CalloutBackground, RoundedCornerShape(10.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_alert_triangle),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = Navy
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "A wrong image can stop the phone from starting. Check the file before you flash.",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = Navy
                )
            }
        },
        buttons = {
            OutlinedButton(
                onClick = onCancel,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text("Cancel", fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
            NavyButton(text = "Flash", onClick = onFlash, modifier = Modifier.weight(1f))
        }
    )
}

/** Popup to type a partition name that is not in the list. */
@Composable
private fun OtherPartitionPopup(
    onDismiss: () -> Unit,
    onContinue: (String) -> Unit
) {
    var partitionName by remember { mutableStateOf("") }
    PopupCard(
        onDismiss = onDismiss,
        title = "Other partition",
        content = {
            OutlinedTextField(
                value = partitionName,
                onValueChange = { partitionName = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Partition name") },
                placeholder = { Text("Type the partition name") },
                shape = RoundedCornerShape(6.dp),
                singleLine = true
            )
        },
        buttons = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text("Cancel", fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
            NavyButton(
                text = "Continue",
                onClick = {
                    // An empty name keeps the popup open.
                    val typed = partitionName.trim()
                    if (typed.isNotEmpty()) onContinue(typed)
                },
                modifier = Modifier.weight(1f)
            )
        }
    )
}

/** Centred popup with a white card over a dimmed screen. */
@Composable
private fun PopupCard(
    onDismiss: () -> Unit,
    title: String,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
    buttons: @Composable RowScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .widthIn(max = 340.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (icon != null) {
                    icon()
                    Spacer(modifier = Modifier.height(16.dp))
                }
                Text(
                    text = title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                content()
                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    buttons()
                }
            }
        }
    }
}

/** Navy square with a white icon, as the icon tiles in the mockup. */
@Composable
private fun NavyTile(iconRes: Int, tile: Dp, iconSize: Dp) {
    Box(
        modifier = Modifier
            .size(tile)
            .background(Navy, RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = null,
            modifier = Modifier.size(iconSize),
            tint = Color.White
        )
    }
}

/** Rounded card that holds a menu list, with a thin border. */
@Composable
private fun MenuCard(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 18.dp)
            .clip(shape)
            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        content = content
    )
}

/** One row of a menu card: name, optional note, optional size and a chevron. */
@Composable
private fun MenuRow(
    name: String,
    description: String? = null,
    meta: String? = null,
    showDivider: Boolean = false,
    chevron: Boolean = true,
    onClick: () -> Unit
) {
    Column {
        if (showDivider) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    fontSize = 16.sp,
                    lineHeight = 21.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (description != null) {
                    Text(
                        text = description,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (meta != null) {
                Text(
                    text = meta,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (chevron) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_chevron_right),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Solid navy button from the mockup: 48 dp tall with 6 dp corners. */
@Composable
private fun NavyButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Navy, contentColor = Color.White),
        modifier = modifier.height(48.dp)
    ) {
        Text(
            text = text,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.3.sp
        )
    }
}

/** Back button at the bottom of every screen, as wide as the content above it (18 dp from each edge). */
@Composable
private fun BackButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, top = 10.dp, end = 18.dp, bottom = 14.dp)
    ) {
        NavyButton(text = "Back", onClick = onClick, modifier = Modifier.fillMaxWidth())
    }
}
