package com.adbhi.myremote

import android.content.Context
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * This phone's identity for the TV: an RSA key and a self-signed certificate.
 * The TV remembers it after pairing, so it is created once and kept.
 */
class Identity(val key: PrivateKey, val cert: X509Certificate) {

    fun sslContext(): SSLContext {
        val pw = "atv".toCharArray()
        val ks = KeyStore.getInstance("PKCS12")
        ks.load(null, null)
        ks.setKeyEntry("me", key, pw, arrayOf(cert))
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(ks, pw)
        // The TV uses its own self-signed certificate, so we accept it as is.
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        return SSLContext.getInstance("TLS").apply {
            init(kmf.keyManagers, arrayOf<TrustManager>(trustAll), SecureRandom())
        }
    }

    companion object {
        fun load(context: Context): Identity {
            val prefs = context.getSharedPreferences("identity", Context.MODE_PRIVATE)
            val k = prefs.getString("key", null)
            val c = prefs.getString("cert", null)
            if (k != null && c != null) {
                try {
                    val key = KeyFactory.getInstance("RSA")
                        .generatePrivate(PKCS8EncodedKeySpec(Base64.decode(k, Base64.NO_WRAP)))
                    val cert = CertificateFactory.getInstance("X.509")
                        .generateCertificate(Base64.decode(c, Base64.NO_WRAP).inputStream()) as X509Certificate
                    return Identity(key, cert)
                } catch (_: Exception) {
                    // fall through and make a new one
                }
            }
            val (key, der) = generate()
            prefs.edit()
                .putString("key", Base64.encodeToString(key.encoded, Base64.NO_WRAP))
                .putString("cert", Base64.encodeToString(der, Base64.NO_WRAP))
                .apply()
            val cert = CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as X509Certificate
            return Identity(key, cert)
        }

        /** Builds a self-signed X.509 v3 certificate by hand (DER), no extra libraries. */
        private fun generate(): Pair<PrivateKey, ByteArray> {
            val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val name = seq(set(seq(oid(2, 5, 4, 3), tlv(0x0C, "atvremote".toByteArray()))))
            val algo = seq(oid(1, 2, 840, 113549, 1, 1, 11), byteArrayOf(0x05, 0x00))
            val from = Date(System.currentTimeMillis() - 86_400_000L)
            val until = Date(from.time + 3650L * 86_400_000L)
            val tbs = seq(
                tlv(0xA0, integer(BigInteger.valueOf(2))),
                integer(BigInteger.valueOf(System.currentTimeMillis())),
                algo,
                name,
                seq(utc(from), utc(until)),
                name,
                kp.public.encoded
            )
            val sig = Signature.getInstance("SHA256withRSA").apply {
                initSign(kp.private)
                update(tbs)
            }.sign()
            val der = seq(tbs, algo, tlv(0x03, byteArrayOf(0) + sig))
            return kp.private to der
        }

        private fun len(n: Int): ByteArray {
            if (n < 128) return byteArrayOf(n.toByte())
            val bytes = ArrayList<Byte>()
            var x = n
            while (x > 0) {
                bytes.add(0, (x and 0xFF).toByte())
                x = x shr 8
            }
            return byteArrayOf((0x80 or bytes.size).toByte()) + bytes.toByteArray()
        }

        private fun tlv(tag: Int, content: ByteArray): ByteArray =
            byteArrayOf(tag.toByte()) + len(content.size) + content

        private fun join(parts: Array<out ByteArray>): ByteArray {
            val out = ByteArrayOutputStream()
            parts.forEach { out.write(it) }
            return out.toByteArray()
        }

        private fun seq(vararg parts: ByteArray) = tlv(0x30, join(parts))
        private fun set(vararg parts: ByteArray) = tlv(0x31, join(parts))
        private fun integer(v: BigInteger) = tlv(0x02, v.toByteArray())

        private fun oid(vararg arcs: Int): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(40 * arcs[0] + arcs[1])
            for (a in arcs.drop(2)) {
                val stack = ArrayList<Int>()
                var v = a
                stack.add(v and 0x7F)
                v = v shr 7
                while (v > 0) {
                    stack.add((v and 0x7F) or 0x80)
                    v = v shr 7
                }
                stack.reversed().forEach { out.write(it) }
            }
            return tlv(0x06, out.toByteArray())
        }

        private fun utc(d: Date): ByteArray {
            val f = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US)
            f.timeZone = TimeZone.getTimeZone("UTC")
            return tlv(0x17, f.format(d).toByteArray(Charsets.US_ASCII))
        }
    }
}
