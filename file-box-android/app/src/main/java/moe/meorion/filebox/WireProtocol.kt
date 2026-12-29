package moe.meorion.filebox

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.EOFException

internal data class FileEntry(val id: String, val name: String, val size: Long, val mime: String)

/** Versioned, bounded metadata; file bodies are streamed rather than held in memory. */
internal object WireProtocol {
    const val SERVICE = "_filebox._tcp."
    const val MAX_FILES = 10_000

    fun request(out: DataOutputStream, command: String) {
        out.writeUTF("FILEBOX/1")
        out.writeUTF(command)
        out.flush()
    }

    fun command(input: DataInputStream): String {
        require(input.readUTF() == "FILEBOX/1") { "不兼容的 Filebox 协议" }
        return input.readUTF()
    }

    fun writeCatalog(out: DataOutputStream, files: List<FileEntry>) {
        require(files.size <= MAX_FILES)
        out.writeInt(files.size)
        files.forEach {
            out.writeUTF(it.id)
            out.writeUTF(it.name)
            out.writeLong(it.size)
            out.writeUTF(it.mime)
        }
        out.flush()
    }

    fun readCatalog(input: DataInputStream): List<FileEntry> {
        val count = input.readInt()
        require(count in 0..MAX_FILES)
        return List(count) {
            FileEntry(input.readUTF(), input.readUTF(), input.readLong(), input.readUTF()).also(::validateEntry)
        }
    }

    fun validateEntry(entry: FileEntry) {
        require(entry.id.matches(Regex("[a-zA-Z0-9-]{1,80}")))
        require(entry.name.length <= 512 && entry.mime.length <= 255 && entry.size >= 0)
    }

    fun copyExactly(input: InputStream, output: OutputStream, size: Long) {
        require(size >= 0)
        val buffer = ByteArray(64 * 1024)
        var remaining = size
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) throw EOFException("文件传输中断")
            output.write(buffer, 0, read)
            remaining -= read
        }
    }
}
