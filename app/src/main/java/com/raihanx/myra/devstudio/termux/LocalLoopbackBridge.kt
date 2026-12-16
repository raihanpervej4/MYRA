package com.raihanx.myra.devstudio.termux

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Authenticated loopback (127.0.0.1) streaming bridge for transferring validated
 * project archives to Termux and receiving built APK outputs back without root
 * or scoped-storage hacks.
 *
 * Created by Raihan Sir.
 */
class LocalLoopbackBridge(
    private val authToken: String,
    private val validatedProjectDir: File,
    private val apkDestinationFile: File
) : AutoCloseable {

    companion object {
        private const val MAX_APK_UPLOAD_BYTES = 350L * 1024L * 1024L
    }

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null

    val port: Int
        get() = serverSocket?.localPort ?: -1

    @Volatile
    var receivedApkBytes: Long = 0L
        private set

    fun start(): Int {
        val ss = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        ss.soTimeout = 0
        serverSocket = ss
        running.set(true)
        acceptThread = Thread({
            while (running.get() && !ss.isClosed) {
                try {
                    val client = ss.accept()
                    Thread({ handleClient(client) }, "MyraBridgeWorker").apply {
                        isDaemon = true
                        start()
                    }
                } catch (_: Exception) {
                    break
                }
            }
        }, "MyraBridgeAccept").apply {
            isDaemon = true
            start()
        }
        return ss.localPort
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 30_000
            val input = BufferedInputStream(s.getInputStream())
            val out = BufferedOutputStream(s.getOutputStream())

            val headerBytes = readHeaders(input) ?: return
            val headerText = headerBytes.toString(Charsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            val requestLine = lines.firstOrNull().orEmpty()
            val parts = requestLine.split(" ")
            if (parts.size < 2) {
                writeStatus(out, 400, "Bad Request")
                return
            }

            val method = parts[0].uppercase()
            val path = parts[1]
            val headers = lines.drop(1)
                .mapNotNull { line ->
                    val idx = line.indexOf(':')
                    if (idx > 0) line.substring(0, idx).trim().lowercase() to line.substring(idx + 1).trim()
                    else null
                }.toMap()

            val providedAuth = headers["authorization"].orEmpty()
            if (!constantTimeEquals("Bearer $authToken", providedAuth)) {
                writeStatus(out, 401, "Unauthorized")
                return
            }

            when {
                method == "GET" && path == "/project.zip" -> serveProjectZip(out)
                method == "POST" && path == "/upload-apk" -> {
                    val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
                    receiveApkUpload(input, out, contentLength)
                }
                else -> writeStatus(out, 404, "Not Found")
            }
        }
    }

    private fun serveProjectZip(out: BufferedOutputStream) {
        val tempZip = File.createTempFile("myra_stage_", ".zip")
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZip))).use { zos ->
                val basePath = validatedProjectDir.canonicalPath
                validatedProjectDir.walkTopDown()
                    .filter { it.isFile && !it.path.contains(".myra_backups") && !it.path.contains("/build/") }
                    .forEach { file ->
                        val rel = file.canonicalPath.removePrefix(basePath).trimStart(File.separatorChar)
                        if (rel.isNotEmpty()) {
                            zos.putNextEntry(ZipEntry(rel.replace(File.separatorChar, '/')))
                            FileInputStream(file).use { fis -> fis.copyTo(zos, 8192) }
                            zos.closeEntry()
                        }
                    }
            }
            val length = tempZip.length()
            val header = "HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\nContent-Length: $length\r\nConnection: close\r\n\r\n"
            out.write(header.toByteArray(Charsets.ISO_8859_1))
            FileInputStream(tempZip).use { fis -> fis.copyTo(out, 16_384) }
            out.flush()
        } finally {
            tempZip.delete()
        }
    }

    private fun receiveApkUpload(input: InputStream, out: BufferedOutputStream, contentLength: Long) {
        if (contentLength <= 0L || contentLength > MAX_APK_UPLOAD_BYTES) {
            writeStatus(out, 413, "Invalid or oversized APK payload")
            return
        }
        apkDestinationFile.parentFile?.mkdirs()
        var totalRead = 0L
        val buffer = ByteArray(16_384)
        FileOutputStream(apkDestinationFile).use { fos ->
            while (totalRead < contentLength) {
                val toRead = minOf(buffer.size.toLong(), contentLength - totalRead).toInt()
                val read = input.read(buffer, 0, toRead)
                if (read <= 0) break
                fos.write(buffer, 0, read)
                totalRead += read
            }
        }
        if (totalRead != contentLength) {
            apkDestinationFile.delete()
            writeStatus(out, 400, "Incomplete APK upload")
            return
        }
        receivedApkBytes = totalRead
        writeStatus(out, 200, "OK")
    }

    private fun readHeaders(input: InputStream): ByteArray? {
        val baos = java.io.ByteArrayOutputStream()
        var state = 0
        while (baos.size() < 16_384) {
            val b = input.read()
            if (b == -1) return null
            baos.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> return baos.toByteArray()
                b == '\r'.code -> 1
                else -> 0
            }
        }
        return null
    }

    private fun writeStatus(out: BufferedOutputStream, code: Int, message: String) {
        val body = message.toByteArray(Charsets.UTF_8)
        val hdr = "HTTP/1.1 $code $message\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        out.write(hdr.toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        out.flush()
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }

    override fun close() {
        running.set(false)
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
    }
}
