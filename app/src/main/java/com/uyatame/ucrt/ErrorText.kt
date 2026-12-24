package com.uyatame.ucrt

/**
 * 失敗を、画面に出す分かる言葉にする(種類は ErrorKind)。種類が分からないときは、例外の名前だけを添えて、
 * 詳しくはログを見るように案内する(英語のメッセージをそのまま出さない)
 */
fun errorText(t: Throwable): String = when (ErrorKind.of(t)) {
    ErrorKind.NOT_FOUND -> S(R.string.err_not_found)
    ErrorKind.NO_PERMISSION -> S(R.string.err_no_permission)
    ErrorKind.DISK_FULL -> S(R.string.err_disk_full)
    ErrorKind.NETWORK -> S(R.string.err_network)
    ErrorKind.OUTPUT_RATE -> S(R.string.err_output_rate)
    ErrorKind.CORRUPT -> S(R.string.err_corrupt)
    ErrorKind.OUT_OF_MEMORY -> S(R.string.err_out_of_memory)
    ErrorKind.USB -> S(R.string.err_usb)
    ErrorKind.UNKNOWN -> S(R.string.err_unknown, t.javaClass.simpleName)
}
