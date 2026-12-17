package com.adbhi.myremote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigInteger
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

const val PAIR_PORT = 6467
const val REMOTE_PORT = 6466

class WrongPinException : Exception("Wrong code")

/** Android TV key codes used by the remote. */
object Keys {
    const val HOME = 3; const val BACK = 4
    const val UP = 19; const val DOWN = 20; const val LEFT = 21; const val RIGHT = 22; const val OK = 23
    const val VOL_UP = 24; const val VOL_DOWN = 25; const val POWER = 26
    const val ENTER = 66; const val DEL = 67; const val MENU = 82
    const val PLAY_PAUSE = 85; const val REWIND = 89; const val FAST_FORWARD = 90
    const val MUTE = 164; const val SETTINGS = 176; const val INPUT = 178
}

/** Pairing on port 6467: the TV shows a 6-character code, we prove we saw it. */
class Pairing(private val ssl: SSLContext, private val myCert: X509Certificate) {
    private var socket: SSLSocket? = null

    private fun outer(block: PbWriter.() -> Unit): ByteArray =
        PbWriter().int(1, 2).int(2, 200).apply(block).toByteArray()

    private fun send(s: SSLSocket, msg: ByteArray) {
        s.outputStream.write(frame(msg))
        s.outputStream.flush()
    }

    private fun read(s: SSLSocket): PbMessage {
        val m = PbMessage.parse(readFrame(s.inputStream))
        val status = m.long(2)
        if (status != 0L && status != 200L) throw Exception("TV refused pairing (status $status)")
        return m
    }

    /** Connects and asks the TV to show a code. Returns when the code is on screen. */
    suspend fun start(host: String, clientName: String) = withContext(Dispatchers.IO) {
        val s = ssl.socketFactory.createSocket() as SSLSocket
        s.connect(InetSocketAddress(host, PAIR_PORT), 6000)
        s.soTimeout = 20000
        s.startHandshake()
        socket = s
        send(s, outer { message(10) { string(1, "atvremote"); string(2, clientName) } })
        while (true) {
            val m = read(s)
            when {
                m.has(11) -> send(s, outer {
                    message(20) {
                        message(1) { int(1, 3); int(2, 6) } // hexadecimal, 6 characters
                        int(3, 1)                            // we are the input side
                    }
                })
                m.has(20) -> send(s, outer {
                    message(30) {
                        message(1) { int(1, 3); int(2, 6) }
                        int(2, 1)
                    }
                })
                m.has(31) -> return@withContext
            }
        }
    }

    /** Sends the hash of both certificates plus the code. Throws WrongPinException if it doesn't match. */
    suspend fun finish(pin: String) = withContext(Dispatchers.IO) {
        val s = socket ?: throw Exception("Pairing not started")
        val code = pin.trim().uppercase()
        if (code.length != 6 || !code.all { it in "0123456789ABCDEF" }) throw WrongPinException()
        val mine = myCert.publicKey as RSAPublicKey
        val tv = (s.session.peerCertificates[0] as X509Certificate).publicKey as RSAPublicKey
        val md = MessageDigest.getInstance("SHA-256")
        md.update(unsigned(mine.modulus))
        md.update(unsigned(mine.publicExponent))
        md.update(unsigned(tv.modulus))
        md.update(unsigned(tv.publicExponent))
        md.update(hex(code.substring(2)))
        val hash = md.digest()
        if ((hash[0].toInt() and 0xFF) != code.substring(0, 2).toInt(16)) throw WrongPinException()
        send(s, outer { message(40) { bytes(1, hash) } })
        while (true) {
            val m = read(s)
            if (m.has(41)) break
        }
        close()
    }

    fun close() {
        try { socket?.close() } catch (_: Exception) {}
        socket = null
    }

    private fun unsigned(b: BigInteger): ByteArray {
        val a = b.toByteArray()
        return if (a.size > 1 && a[0] == 0.toByte()) a.copyOfRange(1, a.size) else a
    }

    private fun hex(s: String): ByteArray = ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
}

/** The remote connection on port 6466. Keeps itself alive by answering the TV's pings. */
class RemoteSession(
    private val ssl: SSLContext,
    val host: String,
    private val scope: CoroutineScope,
    private val listener: Listener
) {
    interface Listener {
        fun onReady(isOn: Boolean)
        fun onClosed(error: Throwable?, wasReady: Boolean)
        fun onVolume(level: Int, max: Int, muted: Boolean)
        fun onCurrentApp(pkg: String)
    }

    // ping, key, ime, power, volume, app links
    private var features = 1L or 2L or 4L or 32L or 64L or 512L
    @Volatile private var socket: SSLSocket? = null
    @Volatile private var ready = false
    private var job: Job? = null
    private val writeLock = Any()
    private var imeCounter = 0L
    private var fieldCounter = 0L

    fun connect() {
        job = scope.launch(Dispatchers.IO) {
            var error: Throwable? = null
            try {
                val s = ssl.socketFactory.createSocket() as SSLSocket
                s.connect(InetSocketAddress(host, REMOTE_PORT), 6000)
                s.soTimeout = 0
                s.startHandshake()
                socket = s
                val input = s.inputStream
                while (isActive) handle(PbMessage.parse(readFrame(input)))
            } catch (e: Throwable) {
                error = e
            } finally {
                try { socket?.close() } catch (_: Exception) {}
                socket = null
            }
            listener.onClosed(error, ready)
        }
    }

    private fun handle(m: PbMessage) {
        when {
            m.has(1) -> {
                val cfg = m.message(1)
                features = features and cfg.long(1)
                write(PbWriter().message(1) {
                    int(1, features)
                    message(2) {
                        int(3, 1)
                        string(4, "1")
                        string(5, "atvremote")
                        string(6, "1.0.0")
                    }
                }.toByteArray())
            }
            m.has(2) -> write(PbWriter().message(2) { int(1, features) }.toByteArray())
            m.has(8) -> write(PbWriter().message(9) { int(1, m.message(8).long(1)) }.toByteArray())
            m.has(40) -> {
                ready = true
                listener.onReady(m.message(40).long(1) != 0L)
            }
            m.has(50) -> {
                val v = m.message(50)
                listener.onVolume(v.long(7).toInt(), v.long(6).toInt(), v.long(8) != 0L)
            }
            m.has(20) -> {
                val ime = m.message(20)
                val app = ime.message(1)
                if (app.long(1) != 0L) imeCounter = app.long(1)
                if (ime.message(2).long(1) != 0L) fieldCounter = ime.message(2).long(1)
                val pkg = app.string(12)
                if (pkg.isNotEmpty()) listener.onCurrentApp(pkg)
            }
            m.has(22) -> {
                val r = m.message(22)
                if (r.has(2)) fieldCounter = r.message(2).long(1)
            }
            m.has(21) -> {
                val b = m.message(21)
                if (imeCounter == 0L) imeCounter = b.long(1)
                if (fieldCounter == 0L) fieldCounter = b.long(2)
            }
        }
    }

    private fun write(bytes: ByteArray) {
        synchronized(writeLock) {
            val out = socket?.outputStream ?: return
            out.write(frame(bytes))
            out.flush()
        }
    }

    private fun sendAsync(bytes: ByteArray) {
        scope.launch(Dispatchers.IO) {
            try { write(bytes) } catch (_: Exception) {}
        }
    }

    /** direction: 3 = short press. */
    fun key(code: Int, direction: Int = 3) =
        sendAsync(PbWriter().message(10) { int(1, code.toLong()); int(2, direction.toLong()) }.toByteArray())

    fun openApp(link: String) =
        sendAsync(PbWriter().message(90) { string(1, link) }.toByteArray())

    fun text(t: String) {
        if (t.isEmpty()) return
        sendAsync(PbWriter().message(21) {
            int(1, imeCounter)
            int(2, fieldCounter)
            message(3) {
                int(1, 1)
                message(2) {
                    int(1, t.length.toLong())
                    int(2, t.length.toLong())
                    string(3, t)
                }
            }
        }.toByteArray())
    }

    fun close() {
        job?.cancel()
        try { socket?.close() } catch (_: Exception) {}
        socket = null
    }
}
