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
import java.util.Locale

/** Action of the USB permission request. Android sends the answer back with this action. */
const val USB_PERMISSION_ACTION = "com.skypin969.skyimg.USB_PERMISSION"

/** Fastboot interface: vendor class, subclass 0x42, protocol 0x03. */
private const val FASTBOOT_SUBCLASS = 0x42
private const val FASTBOOT_PROTOCOL = 0x03
private const val TIMEOUT_MS = 3000
private const val REPLY_SIZE = 64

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
                    onLine("OKAY [ ${secondsSince(start)}s]")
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

/** Seconds since [start], with three decimals in the same form fastboot prints them. */
private fun secondsSince(start: Long): String =
    String.format(Locale.US, "%.3f", (System.nanoTime() - start) / 1_000_000_000.0)
