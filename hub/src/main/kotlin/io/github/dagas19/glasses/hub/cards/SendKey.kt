package io.github.dagas19.glasses.hub.cards

import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * What a program on this computer must show to send something. It lies in a file as one whole HTTP header line,
 * so that curl can read it from there and it never stands in the list of running programs.
 */
class SendKey private constructor(private val header: String) {

    /** [given] = the value of the Authorization header. */
    fun opens(given: String?): Boolean =
        given != null && MessageDigest.isEqual(header.toByteArray(), given.toByteArray())

    companion object {
        private const val NAME = "Authorization: "
        private val shape = Regex("Bearer [0-9a-f]{64}")

        /** The place where `cli/nova` looks. */
        fun usualFile(): Path = Path.of(System.getProperty("user.home"), ".nova-glasses", "send-key")

        /** Makes the file on the first run. Throws [IllegalStateException] when others can read it or it is broken. */
        fun from(file: Path): SendKey {
            val posix = "posix" in file.fileSystem.supportedFileAttributeViews()
            create(file, posix)
            check(!posix || Files.getPosixFilePermissions(file).all { it.name.startsWith("OWNER_") }) {
                "Other people on this computer can read $file. Delete it and start again."
            }
            val header = Files.readString(file).trim().removePrefix(NAME)
            check(shape.matches(header)) { "$file is broken. Delete it and start again." }
            return SendKey(header)
        }

        private fun create(file: Path, posix: Boolean) {
            fun only(rights: String) =
                if (posix) arrayOf(PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(rights)))
                else emptyArray()
            Files.createDirectories(file.parent, *only("rwx------"))
            try {
                Files.createFile(file, *only("rw-------"))
            } catch (_: FileAlreadyExistsException) {
                return
            }
            val key = ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
            Files.writeString(file, "${NAME}Bearer $key\n")
        }
    }
}
