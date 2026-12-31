package com.skypin969.skyimg.fastboot

import java.io.File

/** What a device step does once a phone in fastboot mode is connected. */
sealed interface FastbootAction {
    /** Sends [image] and flashes it to [partition], as FLASH FILE IMG does in Sky Flasher. */
    data class Flash(val partition: String, val image: File) : FastbootAction
    data class SetSlot(val slot: String) : FastbootAction
    data object CheckSlot : FastbootAction
    data object Reboot : FastbootAction
    data object RebootBootloader : FastbootAction
}

/** The fastboot command for this action, or null when the action is not a single command. */
fun FastbootAction.command(): String? = when (this) {
    is FastbootAction.Flash -> null
    is FastbootAction.SetSlot -> "set_active:$slot"
    FastbootAction.CheckSlot -> "getvar:current-slot"
    FastbootAction.Reboot -> "reboot"
    FastbootAction.RebootBootloader -> "reboot-bootloader"
}
