package com.uyatame.ucrt

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.EOFException
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** 失敗の種類の見分け(画面に出す言葉を選ぶため) */
class ErrorKindTest {
    @Test fun classifiesCommonFailures() {
        assertEquals(ErrorKind.NOT_FOUND, ErrorKind.of(FileNotFoundException("/storage/x.flac: open failed: ENOENT (No such file or directory)")))
        assertEquals(ErrorKind.NO_PERMISSION, ErrorKind.of(SecurityException("Permission Denial: reading com.android.externalstorage")))
        assertEquals(ErrorKind.DISK_FULL, ErrorKind.of(IOException("write failed: ENOSPC (No space left on device)")))
        assertEquals(ErrorKind.NETWORK, ErrorKind.of(SocketTimeoutException("Read timed out")))
        assertEquals(ErrorKind.NETWORK, ErrorKind.of(UnknownHostException("nas.local")))
        assertEquals(ErrorKind.OUTPUT_RATE, ErrorKind.of(IllegalArgumentException("Invalid sample rate 384000")))
        assertEquals(ErrorKind.CORRUPT, ErrorKind.of(EOFException()))
        assertEquals(ErrorKind.OUT_OF_MEMORY, ErrorKind.of(OutOfMemoryError("Failed to allocate")))
    }

    @Test fun followsTheCause() {
        val e = IllegalStateException("decode failed", IOException("x", SocketTimeoutException("timed out")))
        assertEquals(ErrorKind.NETWORK, ErrorKind.of(e))
    }

    @Test fun unknownStaysUnknown() {
        assertEquals(ErrorKind.UNKNOWN, ErrorKind.of(IllegalStateException("something odd")))
        assertEquals(ErrorKind.UNKNOWN, ErrorKind.of(NullPointerException()))
    }

    @Test fun diskFullWinsOverGenericWriteErrors() {
        // 書き込みの失敗の中でも、空きが無いことを先に見分ける
        assertEquals(ErrorKind.DISK_FULL, ErrorKind.of(IOException("EACCES? no: ENOSPC (No space left on device)")))
    }
}
