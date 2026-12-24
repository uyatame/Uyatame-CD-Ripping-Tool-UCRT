package com.uyatame.ucrt.legacy.usb

// 本家(app)の player/usb/Usbfs.kt と同じ。代替設定の切り替え(SETINTERFACE)を足した(Android 5.0 より前は Java から切り替えられないため)

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer

/**
 * Linux の usbfs を直接呼び出す小さな層。
 * Android の Java API では等時転送(isochronous)を扱えないため、
 * UsbDeviceConnection から得たファイル記述子に対して ioctl を発行する(root 不要)。
 */
internal object Usbfs {
    private val ioctlFn by lazy { NativeLibrary.getInstance("c").getFunction("ioctl") }

    val PS: Int = Native.POINTER_SIZE

    // struct usbdevfs_urb のフィールド位置(32bit / 64bit で異なる)
    val OFF_TYPE = 0
    val OFF_ENDPOINT = 1
    val OFF_STATUS = 4
    val OFF_FLAGS = 8
    val OFF_BUFFER = if (PS == 8) 16 else 12
    val OFF_BUFLEN = OFF_BUFFER + PS
    val OFF_ACTUAL = OFF_BUFLEN + 4
    val OFF_START = OFF_ACTUAL + 4
    val OFF_NPACKETS = OFF_START + 4
    val OFF_ERRCOUNT = OFF_NPACKETS + 4
    val OFF_SIGNR = OFF_ERRCOUNT + 4
    val OFF_CONTEXT = OFF_SIGNR + 4
    val URB_SIZE = OFF_CONTEXT + PS
    const val ISO_DESC_SIZE = 12

    const val URB_TYPE_ISO: Byte = 0
    const val URB_ISO_ASAP = 0x02

    private fun ioc(dir: Int, nr: Int, size: Int): Int = (dir shl 30) or (size shl 16) or ('U'.code shl 8) or nr
    val SUBMITURB = ioc(2, 10, URB_SIZE) // _IOR
    val DISCARDURB = ioc(0, 11, 0) // _IO
    val REAPURB = ioc(1, 12, PS) // _IOW
    val REAPURBNDELAY = ioc(1, 13, PS) // _IOW(待たない版)
    val GET_SPEED = ioc(0, 31, 0)
    val RESET = ioc(0, 20, 0) // _IO
    val IOCTL = ioc(3, 18, 8 + PS) // _IOWR
    val CONNECT = ioc(0, 23, 0)
    val SETINTERFACE = ioc(2, 4, 8) // _IOR

    /** インターフェースの代替設定を切り替える(カーネルが帯域も確保する)。成功なら true */
    fun setInterface(fd: Int, iface: Int, alt: Int): Boolean {
        val m = Memory(8)
        m.setInt(0, iface)
        m.setInt(4, alt)
        return runCatching { ioctl(fd, SETINTERFACE, m) >= 0 }.getOrDefault(false)
    }

    fun ioctl(fd: Int, req: Int, arg: Pointer?): Int =
        ioctlFn.invokeInt(arrayOf<Any?>(fd, req, arg))

    fun errno(): Int = Native.getLastError()

    private val pollFn by lazy { runCatching { NativeLibrary.getInstance("c").getFunction("poll") }.getOrNull() }

    /**
     * 転送が終わるまで眠って待つ(poll)。usbfs は、終わった転送があると「書き込める」と知らせる。
     * 待つ間は CPU を使わず、終わったらすぐ起きる(決まった間隔で見に行くより、起きる回数が少なく、次の転送の準備も遅れない)。
     * 使えない端末では null を返すので、呼ぶ側は間隔を空けて見に行く方法に戻す
     */
    class CompletionWaiter(private val fd: Int) {
        private val pfd = Memory(8)
        var usable = pollFn != null
            private set

        /** 終わった転送があれば true、時間切れなら false、poll を使えなければ null */
        fun await(timeoutMs: Int): Boolean? {
            val f = pollFn
            if (f == null || !usable) return null
            pfd.setInt(0, fd)
            pfd.setShort(4, (POLLOUT or POLLWRNORM).toShort())
            pfd.setShort(6, 0)
            val r = try {
                f.invokeInt(arrayOf<Any?>(pfd, com.sun.jna.NativeLong(1), timeoutMs))
            } catch (t: Throwable) {
                usable = false
                return null
            }
            if (r < 0) {
                if (errno() == 4) return false // EINTR
                usable = false
                return null
            }
            return r > 0
        }
    }

    private const val POLLOUT = 0x4
    private const val POLLWRNORM = 0x100

    /** 1: low, 2: full, 3: high, 5 以上: super。取得できなければ 0 */
    fun speed(fd: Int): Int = runCatching { ioctl(fd, GET_SPEED, null) }.getOrDefault(0).coerceAtLeast(0)

    /**
     * USB の機器をリセットする(機器が挿した直後と同じ初期状態からやり直し、カーネルのドライバーも機器を見つけ直す)。
     * アプリから電源を切って抜いた状態にはできないので、これがいちばん挿し直しに近い
     */
    fun resetDevice(fd: Int): Boolean = runCatching { ioctl(fd, RESET, null) >= 0 }.getOrDefault(false)

    /** 切り離していたカーネル側のドライバー(Android の USB オーディオ)を、インターフェースに再び接続する */
    fun reconnectKernelDriver(fd: Int, iface: Int): Boolean {
        val m = Memory((8 + PS).toLong())
        m.clear()
        m.setInt(0, iface)
        m.setInt(4, CONNECT)
        if (PS == 8) m.setLong(8, 0) else m.setInt(8, 0)
        return runCatching { ioctl(fd, IOCTL, m) >= 0 }.getOrDefault(false)
    }
}

/** 等時転送 1 回分の要求(URB)とそのデータ領域 */
internal class IsoUrb(val endpoint: Int, val packets: Int, val maxBytes: Int, val feedback: Boolean) {
    val urb = Memory((Usbfs.URB_SIZE + Usbfs.ISO_DESC_SIZE * packets).toLong())
    val buf = Memory(maxBytes.coerceAtLeast(4).toLong())
    val address: Long = Pointer.nativeValue(urb)
    /** このURBに入れた「本物の音声」のフレーム数(無音の埋め草は含まない) */
    var dataFrames = 0
    var epoch = 0
    @Volatile var inFlight = false

    /** パケットの記述(長さ・送れた長さ・状態 × パケット数)。まとめて書き込み・読み出しする */
    private val desc = IntArray(packets * 3)

    /** パケットごとの長さを設定して、送信できる状態にする(ネイティブのメモリへの書き込みは数回にまとめる) */
    fun prepare(lengths: IntArray) {
        urb.clear(Usbfs.URB_SIZE.toLong())
        urb.setByte(Usbfs.OFF_TYPE.toLong(), Usbfs.URB_TYPE_ISO)
        urb.setByte(Usbfs.OFF_ENDPOINT.toLong(), endpoint.toByte())
        urb.setInt(Usbfs.OFF_FLAGS.toLong(), Usbfs.URB_ISO_ASAP)
        urb.setPointer(Usbfs.OFF_BUFFER.toLong(), buf)
        var total = 0
        for (i in 0 until packets) {
            desc[i * 3] = lengths[i]
            desc[i * 3 + 1] = 0
            desc[i * 3 + 2] = 0
            total += lengths[i]
        }
        urb.write(Usbfs.URB_SIZE.toLong(), desc, 0, packets * 3)
        urb.setInt(Usbfs.OFF_BUFLEN.toLong(), total)
        urb.setInt(Usbfs.OFF_NPACKETS.toLong(), packets)
    }

    /** 送り終えたあとのパケットの記述をまとめて読む(長さ・送れた長さ・状態の順に 3 つずつ) */
    fun readDescriptors(): IntArray {
        urb.read(Usbfs.URB_SIZE.toLong(), desc, 0, packets * 3)
        return desc
    }

    fun status(): Int = urb.getInt(Usbfs.OFF_STATUS.toLong())
    fun packetLength(i: Int): Int = urb.getInt((Usbfs.URB_SIZE + i * Usbfs.ISO_DESC_SIZE).toLong())
    fun packetActual(i: Int): Int = urb.getInt((Usbfs.URB_SIZE + i * Usbfs.ISO_DESC_SIZE + 4).toLong())
    fun packetStatus(i: Int): Int = urb.getInt((Usbfs.URB_SIZE + i * Usbfs.ISO_DESC_SIZE + 8).toLong())
}
