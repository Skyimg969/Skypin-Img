package com.skypin969.skyimg.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import java.io.File
import java.util.Locale

/** Same rule as Sky Flasher: the folder named Android is skipped. */
private const val SKIPPED_FOLDER = "Android"
private const val IMAGE_EXTENSION = ".img"

/** One .img file. [folder] is shown under the name, as in Sky Flasher. */
data class ImageFile(val name: String, val folder: String, val file: File, val sizeBytes: Long)

/** Size shown in the file list, for example "64 MB". */
fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", bytes.toDouble() / (1L shl 30))
    bytes >= 1L shl 20 -> "${bytes shr 20} MB"
    else -> "${maxOf(bytes shr 10, 1L)} KB"
}

/** The shared storage root, the same folder Sky Flasher searches on Termux. */
@Suppress("DEPRECATION")
fun sharedStorageRoot(): File = Environment.getExternalStorageDirectory()

fun hasAllFilesAccess(): Boolean = Environment.isExternalStorageManager()

fun allFilesAccessIntent(context: Context): Intent =
    Intent(
        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.parse("package:${context.packageName}")
    )

/**
 * .img files directly in [root] or in one folder below it, sorted by path.
 * Folders named Android and deeper folders are not searched.
 */
fun findImages(root: File): List<ImageFile> {
    val subfolders = root.listFiles()
        ?.filter { it.isDirectory && it.name != SKIPPED_FOLDER }
        ?.sortedBy { it.name }
        ?: emptyList()
    val folders = listOf(root) + subfolders

    val found = mutableListOf<Pair<String, ImageFile>>()
    for (folder in folders) {
        val names = folder.list() ?: continue
        for (name in names) {
            if (!name.lowercase().endsWith(IMAGE_EXTENSION)) continue
            if (!File(folder, name).isFile) continue
            val isRoot = folder == root
            val relativePath = if (isRoot) name else "${folder.name}/$name"
            val shownFolder = if (isRoot) root.path + "/" else folder.name
            val file = File(folder, name)
            found.add(relativePath to ImageFile(name = name, folder = shownFolder, file = file, sizeBytes = file.length()))
        }
    }
    return found.sortedBy { it.first.lowercase() }.map { it.second }
}
