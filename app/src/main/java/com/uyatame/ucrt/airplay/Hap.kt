package com.uyatame.ucrt.airplay

import org.bouncycastle.crypto.digests.SHA512Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.KeyParameter
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/*
 * AirPlay 2 のペアリング(HomeKit の方式)と、そのあとの暗号化した通信。
 * ks-airplay-receiver(GPL-3.0)の hap/・crypto/ と、shairport-sync の pair_ap を参考に Kotlin へ移した。
 *
 * iPhone は AirPlay 2 の受信機に、まず「一時的なペアリング」(PIN 3939 の SRP)をして、
 * そこで決まった鍵で、そのあとの RTSP をすべて暗号化する(ChaCha20-Poly1305)。
 */

/** HomeKit の TLV8(種類・長さ・値。255 バイトを超える値は同じ種類で続けて分ける) */
internal object Tlv8 {
    const val METHOD = 0
    const val IDENTIFIER = 1
    const val SALT = 2
    const val PUBLIC_KEY = 3
    const val PROOF = 4
    const val ENCRYPTED_DATA = 5
    const val STATE = 6
    const val ERROR = 7
    const val SIGNATURE = 10
    const val FLAGS = 19
    const val ERROR_AUTHENTICATION = 2
    const val FLAG_TRANSIENT = 0x10

    fun parse(data: ByteArray): Map<Int, ByteArray> {
        val out = LinkedHashMap<Int, ByteArray>()
        var pos = 0
        var last = -1
        while (pos + 2 <= data.size) {
            val type = data[pos].toInt() and 0xFF
            val len = data[pos + 1].toInt() and 0xFF
            pos += 2
            if (pos + len > data.size) break
            val value = data.copyOfRange(pos, pos + len)
            pos += len
            val prev = out[type]
            out[type] = if (prev != null && type == last) prev + value else value
            last = type
        }
        return out
    }

    class Writer {
        private val out = ByteArrayOutputStream()

        fun add(type: Int, value: ByteArray): Writer {
            var pos = 0
            do {
                val n = minOf(255, value.size - pos)
                out.write(type)
                out.write(n)
                out.write(value, pos, n)
                pos += n
            } while (pos < value.size)
            return this
        }

        fun add(type: Int, oneByte: Int): Writer = add(type, byteArrayOf(oneByte.toByte()))

        fun bytes(): ByteArray = out.toByteArray()
    }

    fun intValue(tlv: Map<Int, ByteArray>, type: Int, fallback: Int): Int {
        val v = tlv[type]
        return if (v == null || v.isEmpty()) fallback else v[0].toInt() and 0xFF
    }
}

/** HKDF-SHA512 と ChaCha20-Poly1305(BouncyCastle) */
internal object HapCrypto {
    const val TAG_LENGTH = 16

    fun hkdf(secret: ByteArray, salt: String, info: String, length: Int = 32): ByteArray {
        val g = HKDFBytesGenerator(SHA512Digest())
        g.init(HKDFParameters(secret, salt.toByteArray(Charsets.US_ASCII), info.toByteArray(Charsets.US_ASCII)))
        val out = ByteArray(length)
        g.generateBytes(out, 0, length)
        return out
    }

    /** "PS-Msg05" のような名前の nonce(前に 4 バイトの 0) */
    fun labelNonce(label: String): ByteArray {
        val n = ByteArray(12)
        val b = label.toByteArray(Charsets.US_ASCII)
        System.arraycopy(b, 0, n, 4, minOf(8, b.size))
        return n
    }

    /** 数で数える nonce(前に 4 バイトの 0、あとに 8 バイトのリトルエンディアン) */
    fun counterNonce(counter: Long): ByteArray {
        val n = ByteArray(12)
        for (i in 0 until 8) n[4 + i] = (counter ushr (8 * i)).toByte()
        return n
    }

    fun seal(key: ByteArray, nonce: ByteArray, data: ByteArray, off: Int = 0, len: Int = data.size, aad: ByteArray? = null): ByteArray {
        val c = ChaCha20Poly1305()
        c.init(true, AEADParameters(KeyParameter(key), 128, nonce, aad))
        val out = ByteArray(c.getOutputSize(len))
        var n = c.processBytes(data, off, len, out, 0)
        n += c.doFinal(out, n)
        return if (n == out.size) out else out.copyOf(n)
    }

    /** 復号する(改ざん・鍵違いは例外) */
    fun open(key: ByteArray, nonce: ByteArray, data: ByteArray, off: Int = 0, len: Int = data.size, aad: ByteArray? = null): ByteArray {
        val c = ChaCha20Poly1305()
        c.init(false, AEADParameters(KeyParameter(key), 128, nonce, aad))
        val out = ByteArray(c.getOutputSize(len))
        var n = c.processBytes(data, off, len, out, 0)
        n += c.doFinal(out, n)
        return if (n == out.size) out else out.copyOf(n)
    }
}

/**
 * SRP-6a(RFC 5054 の 3072 ビットの群、SHA-512、HomeKit の詰め方: k と u は桁をそろえた値、M1 と M2 は最小の長さ)。
 * AirPlay の一時的なペアリングは、利用者 "Pair-Setup"、PIN 3939
 */
internal object Srp {
    val N = BigInteger(
        "FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD129024E088A67CC74020BBEA63B139B22514A08798E3404DD" +
            "EF9519B3CD3A431B302B0A6DF25F14374FE1356D6D51C245E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7ED" +
            "EE386BFB5A899FA5AE9F24117C4B1FE649286651ECE45B3DC2007CB8A163BF0598DA48361C55D39A69163FA8FD24CF5F" +
            "83655D23DCA3AD961C62F356208552BB9ED529077096966D670C354E4ABC9804F1746C08CA18217C32905E462E36CE3B" +
            "E39E772C180E86039B2783A2EC07A28FB5C55DF06F4C52C9DE2BCBF6955817183995497CEA956AE515D2261898FA0510" +
            "15728E5A8AAAC42DAD33170D04507A33A85521ABDF1CBA64ECFB850458DBEF0A8AEA71575D060C7DB3970F85A6E1E4C7" +
            "ABF5AE8CDB0933D71E8C94E04A25619DCEE3D2261AD2EE6BF12FFA06D98A0864D87602733EC86A64521F2B18177B200C" +
            "BBE117577A615D6C770988C0BAD946E208E24FA074E5AB3143DB5BFCE0FD108E4B82D120A93AD2CAFFFFFFFFFFFFFFFF",
        16,
    )
    val G: BigInteger = BigInteger.valueOf(5)
    private const val N_BYTES = 384
    const val USER = "Pair-Setup"

    fun hash(vararg parts: ByteArray): ByteArray {
        val d = MessageDigest.getInstance("SHA-512")
        for (p in parts) d.update(p)
        return d.digest()
    }

    /** 先頭の 0(符号のバイト)を除いたビッグエンディアン */
    fun bytes(n: BigInteger): ByteArray {
        val b = n.toByteArray()
        return if (b.size > 1 && b[0].toInt() == 0) b.copyOfRange(1, b.size) else b
    }

    private fun pad(n: BigInteger): ByteArray {
        val b = bytes(n)
        val out = ByteArray(N_BYTES)
        System.arraycopy(b, 0, out, N_BYTES - b.size, b.size)
        return out
    }

    private fun num(b: ByteArray) = BigInteger(1, b)
    private val k: BigInteger by lazy { num(hash(pad(N), pad(G))) }
    private fun x(salt: ByteArray, pin: String) = num(hash(salt, hash("$USER:$pin".toByteArray(Charsets.UTF_8))))

    private fun m1(salt: ByteArray, a: BigInteger, b: BigInteger, key: ByteArray): ByteArray {
        val hn = hash(bytes(N))
        val hg = hash(bytes(G))
        val xor = ByteArray(hn.size) { (hn[it].toInt() xor hg[it].toInt()).toByte() }
        return hash(xor, hash(USER.toByteArray(Charsets.UTF_8)), salt, bytes(a), bytes(b), key)
    }

    /** 受信機の側: PIN で作り、salt と B を送り、送信元の証明を確かめる */
    class Server(pin: String, random: SecureRandom = SecureRandom()) {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        private val v = G.modPow(x(salt, pin), N)
        private val b = num(ByteArray(32).also { random.nextBytes(it) })
        private val bPub = k.multiply(v).add(G.modPow(b, N)).mod(N)
        var sessionKey: ByteArray? = null
            private set

        fun publicKey(): ByteArray = bytes(bPub)

        /** A と M1 を確かめる。合えば M2、違えば null */
        fun verify(aBytes: ByteArray, proof: ByteArray): ByteArray? {
            // (桁の多すぎる値は、正しい送信元からは来ない)
            if (aBytes.size > N_BYTES) return null
            val a = num(aBytes)
            if (a.mod(N).signum() == 0) return null
            val u = num(hash(pad(a), pad(bPub)))
            if (u.signum() == 0) return null
            val s = a.multiply(v.modPow(u, N)).modPow(b, N)
            val key = hash(bytes(s))
            if (!MessageDigest.isEqual(m1(salt, a, bPub, key), proof)) return null
            sessionKey = key
            return hash(bytes(a), proof, key)
        }
    }

    /** 送信元の側(テストで iPhone の代わりに使う) */
    class Client(random: SecureRandom = SecureRandom()) {
        private val a = num(ByteArray(32).also { random.nextBytes(it) })
        private val aPub = G.modPow(a, N)
        lateinit var sessionKey: ByteArray
            private set
        private lateinit var m1: ByteArray

        fun publicKey(): ByteArray = bytes(aPub)

        fun proof(pin: String, salt: ByteArray, bBytes: ByteArray): ByteArray {
            val bPub = num(bBytes)
            val u = num(hash(pad(aPub), pad(bPub)))
            val xx = x(salt, pin)
            val base = bPub.subtract(k.multiply(G.modPow(xx, N))).mod(N)
            val s = base.modPow(a.add(u.multiply(xx)), N)
            sessionKey = hash(bytes(s))
            m1 = m1(salt, aPub, bPub, sessionKey)
            return m1.copyOf()
        }

        fun checkServer(m2: ByteArray): Boolean = MessageDigest.isEqual(hash(bytes(aPub), m1, sessionKey), m2)
    }
}

/**
 * 受信機の側の HomeKit ペアリング(AirPlay 2 が使う形)。
 * ・一時的なペアリング(M1〜M4、PIN 3939): SRP の鍵が共有の秘密になり、次の要求から通信を暗号化する
 * ・通常のペアリング(M5・M6)と pair-verify にも答える(ホームアプリに入れたとき)。どの送信元も受け入れる
 */
internal class HapPairing(
    private val accessoryId: String,
    private val identity: AirPlayIdentity,
    private val random: SecureRandom = SecureRandom(),
) {
    private var srp: Srp.Server? = null
    private var transientSetup = false
    private var verifySecret: ByteArray? = null

    /** 通信を暗号化する鍵の元(ペアリングが済んだ応答で決まる。応答を送ったあとで暗号化に切り替える) */
    var sharedSecret: ByteArray? = null
        private set

    /** ペアリングが済んで、この送信元を受け入れたか */
    var paired = false
        private set

    /** POST /pair-setup */
    fun setup(body: ByteArray): ByteArray {
        val tlv = Tlv8.parse(body)
        when (Tlv8.intValue(tlv, Tlv8.STATE, -1)) {
            1 -> {
                transientSetup = (Tlv8.intValue(tlv, Tlv8.FLAGS, 0) and Tlv8.FLAG_TRANSIENT) != 0
                val s = Srp.Server(TRANSIENT_PIN, random)
                srp = s
                return Tlv8.Writer().add(Tlv8.STATE, 2).add(Tlv8.SALT, s.salt).add(Tlv8.PUBLIC_KEY, s.publicKey()).bytes()
            }
            3 -> {
                val a = tlv[Tlv8.PUBLIC_KEY]
                val proof = tlv[Tlv8.PROOF]
                val s = srp
                val m2 = if (s == null || a == null || proof == null) null else s.verify(a, proof)
                if (m2 == null) return error(4)
                if (transientSetup) {
                    sharedSecret = s!!.sessionKey
                    paired = true
                }
                return Tlv8.Writer().add(Tlv8.STATE, 4).add(Tlv8.PROOF, m2).bytes()
            }
            5 -> {
                val key = srp?.sessionKey
                val enc = tlv[Tlv8.ENCRYPTED_DATA]
                if (key == null || enc == null) return error(6)
                val encKey = HapCrypto.hkdf(key, "Pair-Setup-Encrypt-Salt", "Pair-Setup-Encrypt-Info")
                try {
                    HapCrypto.open(encKey, HapCrypto.labelNonce("PS-Msg05"), enc)
                } catch (e: Exception) {
                    return error(6)
                }
                val accessoryX = HapCrypto.hkdf(key, "Pair-Setup-Accessory-Sign-Salt", "Pair-Setup-Accessory-Sign-Info")
                val id = accessoryId.toByteArray(Charsets.US_ASCII)
                val pk = identity.edPublicBytes
                val sig = identity.sign(accessoryX + id + pk)
                val inner = Tlv8.Writer().add(Tlv8.IDENTIFIER, id).add(Tlv8.PUBLIC_KEY, pk).add(Tlv8.SIGNATURE, sig).bytes()
                val sealed = HapCrypto.seal(encKey, HapCrypto.labelNonce("PS-Msg06"), inner)
                return Tlv8.Writer().add(Tlv8.STATE, 6).add(Tlv8.ENCRYPTED_DATA, sealed).bytes()
            }
            else -> return error(2)
        }
    }

    /** POST /pair-verify(通常のペアリングのあと、つなぐたびに) */
    fun verify(body: ByteArray): ByteArray {
        val tlv = Tlv8.parse(body)
        when (Tlv8.intValue(tlv, Tlv8.STATE, -1)) {
            1 -> {
                val theirCurve = tlv[Tlv8.PUBLIC_KEY]
                if (theirCurve == null || theirCurve.size != 32) return error(2)
                val keys = PairCrypto.generateX25519()
                val secret = PairCrypto.x25519Secret(keys.priv, theirCurve)
                verifySecret = secret
                val id = accessoryId.toByteArray(Charsets.US_ASCII)
                val sig = identity.sign(keys.pubBytes + id + theirCurve)
                val inner = Tlv8.Writer().add(Tlv8.IDENTIFIER, id).add(Tlv8.SIGNATURE, sig).bytes()
                val key = HapCrypto.hkdf(secret, "Pair-Verify-Encrypt-Salt", "Pair-Verify-Encrypt-Info")
                val sealed = HapCrypto.seal(key, HapCrypto.labelNonce("PV-Msg02"), inner)
                return Tlv8.Writer().add(Tlv8.STATE, 2).add(Tlv8.PUBLIC_KEY, keys.pubBytes).add(Tlv8.ENCRYPTED_DATA, sealed).bytes()
            }
            3 -> {
                val secret = verifySecret
                val enc = tlv[Tlv8.ENCRYPTED_DATA]
                if (secret == null || enc == null) return error(4)
                val key = HapCrypto.hkdf(secret, "Pair-Verify-Encrypt-Salt", "Pair-Verify-Encrypt-Info")
                try {
                    HapCrypto.open(key, HapCrypto.labelNonce("PV-Msg03"), enc)
                } catch (e: Exception) {
                    return error(4)
                }
                // (shairport-sync と同じく、pair-verify の秘密でも通信を暗号化する)
                sharedSecret = secret
                paired = true
                return Tlv8.Writer().add(Tlv8.STATE, 4).bytes()
            }
            else -> return error(2)
        }
    }

    private fun error(state: Int): ByteArray =
        Tlv8.Writer().add(Tlv8.STATE, state).add(Tlv8.ERROR, Tlv8.ERROR_AUTHENTICATION).bytes()

    companion object {
        const val TRANSIENT_PIN = "3939"

        /** 通信の鍵(受信機から見て: 読むときの鍵, 書くときの鍵) */
        fun controlKeys(secret: ByteArray): Pair<ByteArray, ByteArray> =
            HapCrypto.hkdf(secret, "Control-Salt", "Control-Write-Encryption-Key") to
                HapCrypto.hkdf(secret, "Control-Salt", "Control-Read-Encryption-Key")

        /**
         * この pair-setup・pair-verify が HomeKit の形か(以前の形は、生の 32 バイト・68 バイト)。
         * 長さで見分ける(X-Apple-HKP は、以前の形の要求にも付いてくることがあるので見ない。
         * HomeKit の形はどれもこの長さにならない)
         */
        @Suppress("UNUSED_PARAMETER")
        fun isHap(headers: Map<String, String>, body: ByteArray, legacySize: Int): Boolean =
            body.size != legacySize && body.isNotEmpty()
    }
}

/**
 * HomeKit の暗号化した通信: 2 バイトのリトルエンディアンの長さ、最大 1024 バイトの暗号文(長さを追加データにする)、
 * 16 バイトのタグ。向きごとに nonce を数える
 */
internal class HapReader(private val raw: InputStream, private val key: ByteArray) : InputStream() {
    private var counter = 0L
    private var plain = ByteArray(0)
    private var pos = 0

    private fun fill(): Boolean {
        val header = ByteArray(2)
        if (!readFully(header, true)) return false
        val len = (header[0].toInt() and 0xFF) or ((header[1].toInt() and 0xFF) shl 8)
        if (len > FRAME) throw IOException("encrypted frame too long: $len")
        val sealed = ByteArray(len + HapCrypto.TAG_LENGTH)
        readFully(sealed, false)
        plain = try {
            HapCrypto.open(key, HapCrypto.counterNonce(counter++), sealed, aad = header)
        } catch (e: Exception) {
            throw IOException("encrypted frame failed authentication")
        }
        pos = 0
        return true
    }

    private fun readFully(b: ByteArray, eofOk: Boolean): Boolean {
        var off = 0
        while (off < b.size) {
            val n = raw.read(b, off, b.size - off)
            if (n < 0) {
                if (eofOk && off == 0) return false
                throw EOFException("connection closed inside an encrypted frame")
            }
            off += n
        }
        return true
    }

    override fun read(): Int {
        while (pos >= plain.size) if (!fill()) return -1
        return plain[pos++].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (pos >= plain.size) if (!fill()) return -1
        val n = minOf(len, plain.size - pos)
        System.arraycopy(plain, pos, b, off, n)
        pos += n
        return n
    }

    override fun available(): Int = plain.size - pos

    override fun close() = raw.close()

    companion object {
        const val FRAME = 1024
    }
}

/** 1 つの応答をためて、flush で暗号化したフレームにして書く */
internal class HapWriter(private val raw: OutputStream, private val key: ByteArray) : OutputStream() {
    private var counter = 0L
    private val pending = ByteArrayOutputStream()

    override fun write(b: Int) = pending.write(b)
    override fun write(b: ByteArray, off: Int, len: Int) = pending.write(b, off, len)

    override fun flush() {
        val data = pending.toByteArray()
        pending.reset()
        val out = ByteArrayOutputStream(data.size + 64)
        var pos = 0
        while (pos < data.size) {
            val n = minOf(HapReader.FRAME, data.size - pos)
            val header = byteArrayOf(n.toByte(), (n shr 8).toByte())
            out.write(header)
            out.write(HapCrypto.seal(key, HapCrypto.counterNonce(counter++), data, pos, n, header))
            pos += n
        }
        raw.write(out.toByteArray())
        raw.flush()
    }

    override fun close() = raw.close()
}
