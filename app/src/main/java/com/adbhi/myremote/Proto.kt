package com.adbhi.myremote

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream

/** Minimal protobuf writer: just what the Android TV Remote v2 protocol needs. */
class PbWriter {
    private val out = ByteArrayOutputStream()

    private fun varint(value: Long) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v and 0x7FL) or 0x80L).toInt())
            v = v ushr 7
        }
    }

    fun int(field: Int, value: Long): PbWriter {
        varint(((field shl 3) or 0).toLong())
        varint(value)
        return this
    }

    fun bytes(field: Int, value: ByteArray): PbWriter {
        varint(((field shl 3) or 2).toLong())
        varint(value.size.toLong())
        out.write(value)
        return this
    }

    fun string(field: Int, value: String): PbWriter = bytes(field, value.toByteArray(Charsets.UTF_8))

    fun message(field: Int, block: PbWriter.() -> Unit): PbWriter =
        bytes(field, PbWriter().apply(block).toByteArray())

    fun toByteArray(): ByteArray = out.toByteArray()
}

/** Minimal protobuf reader: fields by number, varints as Long, length-delimited as ByteArray. */
class PbMessage private constructor(private val fields: Map<Int, List<Any>>) {
    fun has(field: Int): Boolean = fields.containsKey(field)
    fun long(field: Int): Long = (fields[field]?.firstOrNull() as? Long) ?: 0L
    fun bytes(field: Int): ByteArray = (fields[field]?.firstOrNull() as? ByteArray) ?: ByteArray(0)
    fun string(field: Int): String = String(bytes(field), Charsets.UTF_8)
    fun message(field: Int): PbMessage = parse(bytes(field))

    companion object {
        fun parse(data: ByteArray): PbMessage {
            val map = HashMap<Int, MutableList<Any>>()
            var i = 0
            fun readVarint(): Long {
                var shift = 0
                var result = 0L
                while (true) {
                    val b = data[i++].toInt() and 0xFF
                    result = result or ((b and 0x7F).toLong() shl shift)
                    if ((b and 0x80) == 0) return result
                    shift += 7
                }
            }
            while (i < data.size) {
                val key = readVarint()
                val field = (key ushr 3).toInt()
                val value: Any = when ((key and 7L).toInt()) {
                    0 -> readVarint()
                    2 -> {
                        val len = readVarint().toInt()
                        val b = data.copyOfRange(i, i + len)
                        i += len
                        b
                    }
                    1 -> { i += 8; 0L }
                    5 -> { i += 4; 0L }
                    else -> throw IllegalStateException("Unsupported wire type")
                }
                map.getOrPut(field) { mutableListOf() }.add(value)
            }
            return PbMessage(map)
        }
    }
}

/** Messages on the wire are prefixed with their length as a varint. */
fun frame(msg: ByteArray): ByteArray {
    val w = ByteArrayOutputStream()
    var v = msg.size
    while (v >= 0x80) {
        w.write((v and 0x7F) or 0x80)
        v = v ushr 7
    }
    w.write(v)
    w.write(msg)
    return w.toByteArray()
}

fun readFrame(input: InputStream): ByteArray {
    var shift = 0
    var len = 0
    while (true) {
        val b = input.read()
        if (b < 0) throw EOFException("Connection closed")
        len = len or ((b and 0x7F) shl shift)
        if ((b and 0x80) == 0) break
        shift += 7
    }
    val buf = ByteArray(len)
    var read = 0
    while (read < len) {
        val n = input.read(buf, read, len - read)
        if (n < 0) throw EOFException("Connection closed")
        read += n
    }
    return buf
}
