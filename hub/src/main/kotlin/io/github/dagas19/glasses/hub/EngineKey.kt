package io.github.dagas19.glasses.hub

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermissions

private const val NAME = "SONIOX_API_KEY"

/** The owner's key for the speech engine: from the environment, else from the file `.env`. Null when there is none. */
fun engineKey(environment: Map<String, String> = System.getenv(), file: Path = Path.of(".env")): String? {
    val rows = if (Files.isReadable(file)) Files.readAllLines(file.also(::closeToOthers)) else emptyList()
    val row = rows.lastOrNull { it.startsWith("$NAME=") }
    return (environment[NAME] ?: row?.substringAfter('=')?.trim()?.removeSurrounding("\""))?.ifEmpty { null }
}

/** An editor makes a file that everybody on the computer can read, and this key costs money. */
private fun closeToOthers(file: Path) {
    val rights = Files.getFileAttributeView(file, PosixFileAttributeView::class.java) ?: return
    if (rights.readAttributes().permissions().all { it.name.startsWith("OWNER_") }) return
    rights.setPermissions(PosixFilePermissions.fromString("rw-------"))
    println("Other people on this computer could read $file. Now only you can.")
}
