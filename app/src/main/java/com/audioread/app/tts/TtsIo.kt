package com.audioread.app.tts

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Temp file next to [outFile] (same directory, so the final move is a rename). */
internal fun tempFileFor(outFile: File): File {
    val dir = outFile.absoluteFile.parentFile ?: throw TtsException("Output file has no parent: $outFile")
    if (!dir.exists() && !dir.mkdirs() && !dir.exists()) {
        throw TtsException("Cannot create directory $dir")
    }
    return File(dir, ".${outFile.name}.${UUID.randomUUID().toString().take(8)}.part")
}

/** Moves [tmp] onto [outFile], replacing it. Deletes [tmp] on failure. */
internal fun commitTempFile(tmp: File, outFile: File) {
    try {
        try {
            Files.move(
                tmp.toPath(), outFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), outFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    } catch (e: IOException) {
        tmp.delete()
        throw TtsException("Cannot write $outFile: ${e.message}", e)
    }
}

/** Writes [bytes] to [outFile] atomically (temp file + rename). */
internal fun writeAtomically(outFile: File, bytes: ByteArray) {
    val tmp = tempFileFor(outFile)
    try {
        tmp.writeBytes(bytes)
    } catch (e: IOException) {
        tmp.delete()
        throw TtsException("Cannot write $outFile: ${e.message}", e)
    }
    commitTempFile(tmp, outFile)
}

internal fun localeLabelFor(tag: String): String {
    if (tag.isBlank()) return ""
    val label = Locale.forLanguageTag(tag).getDisplayName(Locale.ENGLISH)
    return label.ifBlank { tag }
}

/** Suspends on an OkHttp call; cancels the call when the coroutine is cancelled. */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isActive) cont.resume(response) else response.close()
        }
    })
}
