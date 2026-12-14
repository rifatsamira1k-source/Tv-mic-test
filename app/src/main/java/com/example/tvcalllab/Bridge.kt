package com.example.tvcalllab

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/** TV-তে চলা ছোট সার্ভার: ব্রাউজারকে পেজ দেয় আর WebSocket-এ মাইকের অডিও পাঠায়। */
class BridgeServer(port: Int, private val html: String, private val onChange: () -> Unit) : NanoWSD(port) {
    val clients = CopyOnWriteArrayList<Ws>()

    override fun openWebSocket(handshake: NanoHTTPD.IHTTPSession): NanoWSD.WebSocket = Ws(handshake, this)

    override fun serveHttp(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response =
        NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "text/html; charset=utf-8", html)

    fun broadcast(data: ByteArray) {
        for (c in clients) {
            try { c.send(data) } catch (e: IOException) { }
        }
    }

    class Ws(h: NanoHTTPD.IHTTPSession, private val owner: BridgeServer) : NanoWSD.WebSocket(h) {
        override fun onOpen() { owner.clients.add(this); owner.onChange() }
        override fun onClose(code: NanoWSD.WebSocketFrame.CloseCode?, reason: String?, initiatedByRemote: Boolean) {
            owner.clients.remove(this); owner.onChange()
        }
        override fun onMessage(message: NanoWSD.WebSocketFrame?) {}
        override fun onPong(pong: NanoWSD.WebSocketFrame?) {}
        override fun onException(exception: IOException?) {}
    }
}

/** ল্যাপটপের ব্রাউজারে যে পেজটা খুলবে (টিভির মাইক শোনার জন্য)। */
const val LISTENER_HTML = """<!DOCTYPE html><html lang="bn"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>টিভির মাইক</title>
<style>
body{margin:0;font-family:system-ui,sans-serif;background:#0b141a;color:#e9edef;display:grid;place-items:center;min-height:100vh;text-align:center}
button{font:inherit;background:#1fa855;color:#fff;border:0;border-radius:999px;padding:16px 36px;font-size:20px;cursor:pointer}
#bar{width:min(420px,80vw);height:14px;background:#24343d;border-radius:7px;overflow:hidden;margin:24px auto}
#bar i{display:block;height:100%;width:0;background:#1fa855}
small{color:#8696a0}
</style></head><body><div>
<h1>টিভির মাইক লাইভ</h1>
<p id="st">শুরু করতে নিচের বোতাম চাপুন</p>
<button id="go">শুনতে শুরু করুন</button>
<div id="bar"><i></i></div>
<small>টিভির কাছে কথা বলুন, এখানে শুনতে পাবেন</small>
</div>
<script>
var ctx, ws, nextT = 0, RATE = 16000;
function st(t){ document.getElementById('st').textContent = t; }
document.getElementById('go').onclick = function(){
  ctx = new (window.AudioContext || window.webkitAudioContext)({latencyHint: 0});
  ctx.resume(); connect(); this.hidden = true;
};
function connect(){
  ws = new WebSocket('ws://' + location.host + '/');
  ws.binaryType = 'arraybuffer';
  ws.onopen = function(){ st('সংযুক্ত। টিভির কাছে কথা বলুন'); };
  ws.onclose = function(){ st('সংযোগ ছিঁড়েছে, আবার চেষ্টা করছি...'); setTimeout(connect, 1500); };
  ws.onmessage = function(e){ play(e.data); };
}
function play(buf){
  var s = new Int16Array(buf), n = s.length, f = new Float32Array(n), peak = 0;
  for (var i = 0; i < n; i++){ f[i] = s[i] / 32768; var a = Math.abs(f[i]); if (a > peak) peak = a; }
  var ab = ctx.createBuffer(1, n, RATE); ab.copyToChannel(f, 0);
  var src = ctx.createBufferSource(); src.buffer = ab; src.connect(ctx.destination);
  var now = ctx.currentTime;
  if (nextT < now + 0.03 || nextT > now + 0.5) nextT = now + 0.08;
  src.start(nextT); nextT += n / RATE;
  document.querySelector('#bar i').style.width = Math.min(100, peak * 140) + '%';
}
</script></body></html>"""
