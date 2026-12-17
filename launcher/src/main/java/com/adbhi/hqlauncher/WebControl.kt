package com.adbhi.hqlauncher

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/**
 * A tiny page on the TV: open http://<tv-ip>:8765 on any phone on the home Wi-Fi
 * to switch the skin and upload a wallpaper. Only reachable inside your home network.
 */
object WebControl {
    const val PORT = 8765
    private const val MAX_BODY = 20 * 1024 * 1024
    @Volatile private var started = false

    fun start(ctx: Context) {
        if (started) return
        started = true
        thread(name = "hq-web", isDaemon = true) {
            val server = try { ServerSocket(PORT) } catch (e: Throwable) { started = false; return@thread }
            while (true) {
                val s = try { server.accept() } catch (e: Throwable) { break }
                thread(isDaemon = true) { try { handle(s) } catch (e: Throwable) { } finally { try { s.close() } catch (e: Throwable) { } } }
            }
        }
    }

    fun address(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress?.let { "http://$it:$PORT" }
    } catch (e: Throwable) { null }

    private fun handle(s: Socket) {
        s.soTimeout = 30_000
        val input = s.getInputStream()
        val head = readHead(input) ?: return
        val lines = head.split("\r\n")
        val parts = lines.first().split(" ")
        if (parts.size < 2) return
        val method = parts[0]
        val target = parts[1]
        val length = lines.drop(1).firstOrNull { it.lowercase().startsWith("content-length:") }
            ?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0
        if (length > MAX_BODY) { send(s.getOutputStream(), 413, "text/plain", "Picture too large (max 20 MB)".toByteArray()); return }
        val body = if (length > 0) readBytes(input, length) else ByteArray(0)

        val path = target.substringBefore('?')
        val q = target.substringAfter('?', "").split('&').filter { '=' in it }
            .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        val skin = skinById(q["skin"]).id
        val kids = q["kids"] == "1"
        val out = s.getOutputStream()

        when {
            method == "GET" && path == "/" -> send(out, 200, "text/html; charset=utf-8", page().toByteArray())
            method == "POST" && path == "/skin" -> { Store.skinId = skin; ok(out) }
            method == "POST" && path == "/wall" -> {
                if (Store.saveWallpaper(skin, kids, body)) ok(out)
                else send(out, 400, "text/plain", "That file isn't a picture".toByteArray())
            }
            method == "POST" && path == "/wall/clear" -> { Store.clearWallpaper(skin, kids); ok(out) }
            else -> send(out, 404, "text/plain", "Not found".toByteArray())
        }
    }

    private fun ok(out: OutputStream) = send(out, 200, "text/plain", "ok".toByteArray())

    private fun readHead(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var last4 = 0
        while (buf.size() < 16 * 1024) {
            val b = input.read()
            if (b < 0) return null
            buf.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) return String(buf.toByteArray(), Charsets.ISO_8859_1)
        }
        return null
    }

    private fun readBytes(input: InputStream, n: Int): ByteArray {
        val data = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = input.read(data, off, n - off)
            if (r < 0) break
            off += r
        }
        return data
    }

    private fun send(out: OutputStream, code: Int, type: String, body: ByteArray) {
        val reason = when (code) { 200 -> "OK"; 400 -> "Bad Request"; 404 -> "Not Found"; else -> "Error" }
        out.write("HTTP/1.1 $code $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(body)
        out.flush()
    }

    private fun page(): String {
        val current = Store.skinId
        val buttons = SKINS.joinToString("") { sk ->
            val hex = "#%06X".format(sk.accent.toArgb() and 0xFFFFFF)
            """<button class="skin${if (sk.id == current) " on" else ""}" style="--a:$hex" onclick="setSkin('${sk.id}')">${sk.name}</button>"""
        }
        val options = SKINS.joinToString("") { """<option value="${it.id}"${if (it.id == current) " selected" else ""}>${it.name}</option>""" }
        return """<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>HQ TV look</title>
<style>
body{margin:0;background:#05070b;color:#eef3f7;font:16px system-ui,sans-serif;padding:20px}
h1{font-size:22px;margin:0 0 4px}p{color:#9fb0bd;margin:0 0 18px}
h2{font-size:15px;letter-spacing:2px;color:#9fb0bd;margin:26px 0 10px}
.skins{display:grid;grid-template-columns:1fr 1fr;gap:10px}
.skin{height:64px;border-radius:12px;border:2px solid #223;background:#0c1118;color:#eef3f7;font-size:17px;font-weight:600;border-left:8px solid var(--a)}
.skin.on{border-color:var(--a)}
select,input,button{font:inherit}
select{width:100%;padding:12px;border-radius:10px;background:#0c1118;color:#eef3f7;border:1px solid #223}
label{display:flex;gap:10px;align-items:center;margin:12px 0}
.go{width:100%;height:54px;border-radius:12px;border:0;background:#22d3ff;color:#001018;font-weight:700;margin-top:12px}
.plain{width:100%;height:48px;border-radius:12px;border:1px solid #223;background:transparent;color:#eef3f7;margin-top:10px}
#msg{margin-top:14px;color:#7df9ff;min-height:22px}
</style></head><body>
<h1>Your TV's look</h1><p>Changes show on the TV straight away.</p>
<h2>SKIN</h2><div class="skins">$buttons</div>
<h2>WALLPAPER</h2>
<select id="ws">$options</select>
<label><input type="checkbox" id="kids"> For the kids' home screen</label>
<input type="file" id="file" accept="image/*">
<button class="go" onclick="upload()">Set as wallpaper</button>
<button class="plain" onclick="clearWall()">Remove wallpaper</button>
<div id="msg" role="status"></div>
<script>
const msg=t=>document.getElementById('msg').textContent=t;
async function setSkin(id){const r=await fetch('/skin?skin='+id,{method:'POST'});if(r.ok)location.reload();else msg('Could not change the skin');}
function q(){return 'skin='+document.getElementById('ws').value+'&kids='+(document.getElementById('kids').checked?1:0);}
async function upload(){const f=document.getElementById('file').files[0];if(!f){msg('Pick a picture first');return;}
 msg('Sending…');const r=await fetch('/wall?'+q(),{method:'POST',body:f});msg(r.ok?'Done — check your TV':await r.text());}
async function clearWall(){const r=await fetch('/wall/clear?'+q(),{method:'POST'});msg(r.ok?'Wallpaper removed':'Could not remove it');}
</script></body></html>"""
    }
}
