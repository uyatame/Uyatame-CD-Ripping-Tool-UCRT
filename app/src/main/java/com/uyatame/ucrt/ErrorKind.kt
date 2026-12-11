package com.uyatame.ucrt

/**
 * 失敗の種類。画面には例外の名前や英語のメッセージではなく、種類ごとの分かる言葉を出す(言葉は ErrorText)。
 * 細かい中身はログに残す。Android の部品には頼らない(PC 上の単体テストで確かめられるように)
 */
enum class ErrorKind {
    /** ファイルが見つからない(移動・削除・SD カードを抜いたなど) */
    NOT_FOUND,
    /** 読む・書く許可がない(フォルダーの許可が外れたなど) */
    NO_PERMISSION,
    /** 保存先の空きが無い */
    DISK_FULL,
    /** ネットワーク(NAS・ストリーミング)につながらない・途中で切れた */
    NETWORK,
    /** 出力先が、その周波数を受け付けない */
    OUTPUT_RATE,
    /** ファイルが壊れている・途中で終わっている */
    CORRUPT,
    /** メモリが足りない(とても大きいファイル・壊れたファイル) */
    OUT_OF_MEMORY,
    /** USB の機器(CD ドライブ・DAC)との通信が切れた */
    USB,
    /** 上のどれでもない */
    UNKNOWN;

    companion object {
        /** 例外(原因をたどる)から種類を決める */
        fun of(t: Throwable): ErrorKind {
            var e: Throwable? = t
            var depth = 0
            while (e != null && depth < 8) {
                val k = classify(e.javaClass.name, e.message.orEmpty())
                if (k != UNKNOWN) return k
                e = e.cause
                depth++
            }
            return UNKNOWN
        }

        /** 例外の型の名前とメッセージから種類を決める */
        fun classify(className: String, message: String): ErrorKind {
            val name = className.substringAfterLast('.')
            val m = message.lowercase()
            return when {
                name == "OutOfMemoryError" -> OUT_OF_MEMORY
                "enospc" in m || "no space left" in m -> DISK_FULL
                name == "SecurityException" || name == "AccessDeniedException" ||
                    "eacces" in m || "permission denial" in m || "permission denied" in m -> NO_PERMISSION
                name == "FileNotFoundException" || name == "NoSuchFileException" || "enoent" in m ||
                    "no such file" in m -> NOT_FOUND
                "invalid sample rate" in m -> OUTPUT_RATE
                name == "SocketTimeoutException" || name == "UnknownHostException" || name == "ConnectException" ||
                    name == "NoRouteToHostException" || name == "SocketException" || name == "SSLException" ||
                    name == "SMBApiException" || name == "TransportException" ||
                    "timed out" in m || "connection reset" in m || "connection refused" in m || "broken pipe" in m -> NETWORK
                "usb" in m && ("disconnect" in m || "detach" in m || "transfer" in m || "not connected" in m) -> USB
                name == "EOFException" || "unexpected end" in m || "corrupt" in m || "malformed" in m ||
                    "bad header" in m || "invalid header" in m -> CORRUPT
                else -> UNKNOWN
            }
        }
    }
}
