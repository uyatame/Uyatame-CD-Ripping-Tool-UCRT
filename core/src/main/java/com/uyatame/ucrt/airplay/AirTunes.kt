package com.uyatame.ucrt.airplay

import java.math.BigInteger
import java.security.KeyFactory
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAPublicKeySpec
import javax.crypto.Cipher

/**
 * 初代 AirTunes (AirPort Express) の RSA 公開鍵。ANNOUNCE の SDP に載せる
 * ストリーム鍵 (rsaaeskey) の暗号化に使う。公開指数は 65537。
 * この鍵ペアは 2011 年に公開されて以来、あらゆるオープンソース RAOP
 * 実装にプロトコル定数として含まれているもの (送信には公開側だけが必要)。
 */
internal object AirTunes {
    private const val MODULUS_HEX =
        "E7D744F2A2E2788B6C1F55A08EB70544A8FA7945AA8BE6C62CE5F51CBDD4DC6842FE3D1083DD2EDEC1BFD4252DC02E6F398BDF0E6148EA84855E2E442DA6D62664F674A1F304929ADE4F6893EF2DF6E711A8C77A0D91C9D980822E50D12922AFEA40EA9F0E14C0F76938C5F3882FC0323DD9FE55155F51BB5921C201629FD73352D5E2EFAABF9BA048D7B813A2B6767F6C3CCF1EB4CE673D037B0D2EA30C5FFFEB06F8D08ADDE409571A9C689FEF10728855DD8CFB9A8BEF5C8943EF3B5FAA15DDE698BEDDF3599603EB3E6F61372BB628F6559F599A78BF500687AA7F4976C0562D412956F8989E18A6355BD81597825E0FC875343EC782117625CDBF98447B"

    private fun publicKey(): RSAPublicKey {
        val spec = RSAPublicKeySpec(BigInteger(MODULUS_HEX, 16), BigInteger.valueOf(65537))
        return KeyFactory.getInstance("RSA").generatePublic(spec) as RSAPublicKey
    }

    /** AES ストリーム鍵を RSA-OAEP (SHA-1) で暗号化する (256 バイトになる)。 */
    fun wrapKey(aesKey: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-1AndMGF1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey())
        return cipher.doFinal(aesKey)
    }
}
