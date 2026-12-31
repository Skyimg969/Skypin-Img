package com.skypin969.skyimg.fastboot

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import java.io.File
import java.util.Locale

/** Action of the USB permission request. Android sends the answer back with this action. */
const val USB_PERMISSION_ACTION = "com.skypin969.skyimg.USB_PERMISSION"

/** Fastboot interface: vendor class, subclass 0x42, protocol 0x03. */
private const val FASTBOOT_SUBCLASS = 0x42
private const val FASTBOOT_PROTOCOL = 0x03
private const val TIMEOUT_MS = 3000
private const val REPLY_SIZE = 64
private const val CHUNK_SIZE = 16 * 1024
private const val DATA_TIMEOUT_MS = 30000
private const val FLASH_TIMEOUT_MS = 120000

/** A phone in fastboot mode on USB, or null if none is connected. */
fun findFastbootDevice(usb: UsbManager): UsbDevice? =
    usb.deviceList.values.firstOrNull { device -> fastbootInterface(device) != null }

private fun fastbootInterface(device: UsbDevice): UsbInterface? =
    (0 until device.interfaceCount)
        .map { device.getInterface(it) }
        .firstOrNull { isFastboot(it) }

private fun isFastboot(usbInterface: UsbInterface): Boolean =
    usbInterface.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC &&
        usbInterface.interfaceSubclass == FASTBOOT_SUBCLASS &&
        usbInterface.interfaceProtocol == FASTBOOT_PROTOCOL

/** Asks Android for permission to use the device. The answer arrives as a broadcast. */
fun requestUsbPermission(context: Context, usb: UsbManager, device: UsbDevice) {
    val intent = Intent(USB_PERMISSION_ACTION).setPackage(context.packageName)
    val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
    val pending = PendingIntent.getBroadcast(context, 0, intent, flags)
    usb.requestPermission(device, pending)
}

/** An open connection to a phone in fastboot mode. */
class FastbootLink private constructor(
    private val connection: UsbDeviceConnection,
    private val usbInterface: UsbInterface,
    private val bulkOut: UsbEndpoint,
    private val bulkIn: UsbEndpoint
) {
    /**
     * Sends one command and passes each reply line to [onLine], written the way fastboot prints it.
     * Returns true when the phone answers OKAY.
     */
    fun run(command: String, onLine: (String) -> Unit): Boolean {
        val start = System.nanoTime()
        val request = command.toByteArray(Charsets.US_ASCII)
        if (connection.bulkTransfer(bulkOut, request, request.size, TIMEOUT_MS) < 0) {
            onLine("FAILED (no response from device)")
            return false
        }
        val buffer = ByteArray(REPLY_SIZE)
        while (true) {
            val length = connection.bulkTransfer(bulkIn, buffer, buffer.size, TIMEOUT_MS)
            if (length < 4) {
                onLine("FAILED (no response from device)")
                return false
            }
            val reply = String(buffer, 0, length, Charsets.US_ASCII)
            val body = reply.substring(4)
            when (reply.substring(0, 4)) {
                "INFO" -> onLine("(bootloader) $body")
                "OKAY" -> {
                    printResult(command, body.trim(), start, onLine)
                    onLine("Finished. Total time: ${secondsSince(start)}s")
                    return true
                }
                "FAIL" -> {
                    onLine("FAILED (remote: '$body')")
                    return false
                }
                else -> {
                    onLine(reply)
                    return false
                }
            }
        }
    }

    /**
     * Sends [file] to the phone, then flashes it to [partition], in the same steps as 'fastboot flash'.
     * Each reply line is passed to [onLine]. Returns true when both steps answer OKAY.
     */
    fun flash(partition: String, file: File, onLine: (String) -> Unit): Boolean {
        val target = resolvePartition(partition, onLine) ?: return false
        val size = file.length()
        val sendStart = System.nanoTime()
        if (!send(String.format(Locale.US, "download:%08x", size))) return noResponse(onLine)
        val (dataCode, dataBody) = readFinal(TIMEOUT_MS, onLine) ?: return noResponse(onLine)
        if (dataCode != "DATA") return failed(onLine, dataCode, dataBody)
        if (!sendFile(file)) return noResponse(onLine)
        val (sentCode, sentBody) = readFinal(FLASH_TIMEOUT_MS, onLine) ?: return noResponse(onLine)
        if (sentCode != "OKAY") return failed(onLine, sentCode, sentBody)
        onLine(statusLine("Sending '$target' (${size / 1024} KB)", sendStart))

        val writeStart = System.nanoTime()
        if (!send("flash:$target")) return noResponse(onLine)
        val (writeCode, writeBody) = readFinal(FLASH_TIMEOUT_MS, onLine) ?: return noResponse(onLine)
        if (writeCode != "OKAY") return failed(onLine, writeCode, writeBody)
        onLine(statusLine("Writing '$target'", writeStart))
        onLine("Finished. Total time: ${secondsSince(sendStart)}s")
        return true
    }

    /**
     * Same as fastboot without --slot: a partition with slots (has-slot is yes) gets the active slot
     * added to its name, so boot becomes boot_a or boot_b. Returns null when the slot cannot be read.
     */
    private fun resolvePartition(partition: String, onLine: (String) -> Unit): String? {
        if (getVar("has-slot:$partition", onLine) != "yes") return partition
        val slot = getVar("current-slot", onLine)?.removePrefix("_")?.trim()
        if (slot.isNullOrEmpty()) {
            onLine("FAILED (could not read current slot)")
            return null
        }
        return "${partition}_$slot"
    }

    /** Runs 'getvar' and returns its value, or null when the phone does not answer OKAY. */
    private fun getVar(name: String, onLine: (String) -> Unit): String? {
        if (!send("getvar:$name")) return null
        val (code, body) = readFinal(TIMEOUT_MS, onLine) ?: return null
        return if (code == "OKAY") body.trim() else null
    }

    private fun send(command: String): Boolean {
        val request = command.toByteArray(Charsets.US_ASCII)
        return connection.bulkTransfer(bulkOut, request, request.size, TIMEOUT_MS) == request.size
    }

    /** Sends the file in chunks. Returns false when a chunk is not fully sent. */
    private fun sendFile(file: File): Boolean = file.inputStream().use { input ->
        val buffer = ByteArray(CHUNK_SIZE)
        var sent = true
        while (sent) {
            val count = input.read(buffer)
            if (count <= 0) break
            sent = connection.bulkTransfer(bulkOut, buffer, count, DATA_TIMEOUT_MS) == count
        }
        sent
    }

    /** Reads replies until a final one. INFO lines go to [onLine]. Returns the code and the rest of the reply. */
    private fun readFinal(timeoutMs: Int, onLine: (String) -> Unit): Pair<String, String>? {
        val buffer = ByteArray(REPLY_SIZE)
        while (true) {
            val length = connection.bulkTransfer(bulkIn, buffer, buffer.size, timeoutMs)
            if (length < 4) return null
            val reply = String(buffer, 0, length, Charsets.US_ASCII)
            val code = reply.substring(0, 4)
            val body = reply.substring(4)
            if (code != "INFO") return code to body
            onLine("(bootloader) $body")
        }
    }

    private fun failed(onLine: (String) -> Unit, code: String, body: String): Boolean {
        onLine(if (code == "FAIL") "FAILED (remote: '$body')" else "FAILED (unexpected reply: $code$body)")
        return false
    }

    private fun noResponse(onLine: (String) -> Unit): Boolean {
        onLine("FAILED (no response from device)")
        return false
    }

    fun close() {
        connection.releaseInterface(usbInterface)
        connection.close()
    }

    companion object {
        /** Opens the fastboot interface of [device], or returns null if that is not possible. */
        fun open(usb: UsbManager, device: UsbDevice): FastbootLink? {
            val usbInterface = fastbootInterface(device) ?: return null
            val connection = usb.openDevice(device) ?: return null
            if (!connection.claimInterface(usbInterface, true)) {
                connection.close()
                return null
            }
            val bulk = (0 until usbInterface.endpointCount)
                .map { usbInterface.getEndpoint(it) }
                .filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
            val bulkIn = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_IN }
            val bulkOut = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }
            if (bulkIn == null || bulkOut == null) {
                connection.releaseInterface(usbInterface)
                connection.close()
                return null
            }
            return FastbootLink(connection, usbInterface, bulkOut, bulkIn)
        }
    }
}

/** Time column as fastboot prints it, for example OKAY [  0.541s]. */
private fun okayTime(start: Long): String =
    String.format(Locale.US, "OKAY [%7.3fs]", (System.nanoTime() - start) / 1_000_000_000.0)

/** A status line as fastboot prints it: the message, then OKAY and the time on the same line. */
private fun statusLine(message: String, start: Long): String = "${message.padEnd(49)} ${okayTime(start)}"

/** The lines fastboot prints for a successful command, before 'Finished'. */
private fun printResult(command: String, body: String, start: Long, onLine: (String) -> Unit) {
    when {
        command.startsWith("getvar:") -> onLine("${command.removePrefix("getvar:")}: $body")
        command.startsWith("set_active:") ->
            onLine(statusLine("Setting current slot to '${command.removePrefix("set_active:")}'", start))
        command == "reboot" -> onLine(statusLine("Rebooting", start))
        command == "reboot-bootloader" -> onLine(statusLine("Rebooting into bootloader", start))
        else -> onLine(okayTime(start))
    }
}

/** Seconds since [start], with three decimals in the same form fastboot prints them. */
private fun secondsSince(start: Long): String =
    String.format(Locale.US, "%.3f", (System.nanoTime() - start) / 1_000_000_000.0)
