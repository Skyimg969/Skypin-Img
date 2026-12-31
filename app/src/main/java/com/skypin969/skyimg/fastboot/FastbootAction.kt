package com.skypin969.skyimg.fastboot

/** What a device step does once a phone in fastboot mode is connected. */
sealed interface FastbootAction {
    /** Only waits for the phone, as the file flow does before flashing. */
    data object Detect : FastbootAction
    data class SetSlot(val slot: String) : FastbootAction
    data object CheckSlot : FastbootAction
    data object Reboot : FastbootAction
    data object RebootBootloader : FastbootAction
}

/** The fastboot command for this action, or null when the action sends none. */
fun FastbootAction.command(): String? = when (this) {
    FastbootAction.Detect -> null
    is FastbootAction.SetSlot -> "set_active:$slot"
    FastbootAction.CheckSlot -> "getvar:current-slot"
    FastbootAction.Reboot -> "reboot"
    FastbootAction.RebootBootloader -> "reboot-bootloader"
}
