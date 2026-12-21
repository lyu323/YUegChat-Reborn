/* YUegChat 局域网消息中心 · 管理站点逻辑（零依赖，轮询 2s） */
(function () {
  'use strict';
  var $ = function (id) { return document.getElementById(id); };
  var RATE = new Array(12).fill(0);      // 5s 粒度 × 12 = 60s
  var RATE_ENC = new Array(12).fill(0);
  var lastRateTs = Date.now();
  var token = new URLSearchParams(location.search).get('token') || '';

  function headers() {
    return token ? { 'X-YuegChat-Token': token, 'Content-Type': 'application/json' }
                 : { 'Content-Type': 'application/json' };
  }
  function get(path) {
    return fetch(path, { headers: headers() }).then(function (r) {
      if (!r.ok) throw new Error('HTTP ' + r.status);
      return r.json();
    });
  }
  function post(path, obj) {
    return fetch(path, { method: 'POST', headers: headers(), body: JSON.stringify(obj) })
      .then(function (r) { return r.json(); });
  }
  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function ts(ms) {
    var d = new Date(Number(ms) || Date.now());
    return ('0' + d.getHours()).slice(-2) + ':' + ('0' + d.getMinutes()).slice(-2)
         + ':' + ('0' + d.getSeconds()).slice(-2);
  }
  function uptime(sec) {
    sec = Number(sec) || 0;
    if (sec < 60) return sec + ' 秒';
    if (sec < 3600) return Math.floor(sec / 60) + ' 分 ' + (sec % 60) + ' 秒';
    return Math.floor(sec / 3600) + ' 时 ' + Math.floor(sec % 3600 / 60) + ' 分';
  }
  function preview(text, crypto) {
    if (crypto && crypto !== 'none') return '[' + esc(crypto) + ' 密文 · ' + (text ? text.length : 0) + ' 字 · 不解密]';
    var t = String(text || '');
    if (t.indexOf('YGE1:') === 0) { try { return '📨 信封：' + esc(JSON.parse(t.slice(5)).payload || ''); } catch (e) {} }
    return esc(t.length > 160 ? t.slice(0, 160) + '…' : t);
  }
  function setState(ok, msg) {
    var e = $('state');
    e.className = 'badge ' + (ok ? 'ok' : 'bad');
    e.textContent = ok ? (msg || '运行中') : (msg || '连接失败');
  }

  function drawChart() {
    var c = $('chart'), ctx = c.getContext('2d');
    var w = c.width = c.clientWidth * (window.devicePixelRatio || 1);
    var h = c.height = 120 * (window.devicePixelRatio || 1);
    ctx.clearRect(0, 0, w, h);
    var max = Math.max.apply(null, RATE.concat([1]));
    var bw = w / RATE.length;
    for (var i = 0; i < RATE.length; i++) {
      var total = RATE[i], enc = RATE_ENC[i];
      var bh = (total / max) * (h * 0.78);
      var x = i * bw + bw * 0.18, y = h - bh - 8;
      var g = ctx.createLinearGradient(0, y, 0, h);
      g.addColorStop(0, '#00E5FF'); g.addColorStop(1, '#297BFF');
      ctx.fillStyle = g;
      ctx.fillRect(x, y, bw * 0.64, bh);
      if (enc > 0) {
        var eh = (enc / max) * (h * 0.78);
        ctx.fillStyle = '#7C4DFF';
        ctx.fillRect(x, h - eh - 8, bw * 0.64, eh);
      }
    }
    ctx.strokeStyle = 'rgba(255,255,255,.06)'; ctx.lineWidth = 1;
    for (var k = 1; k < 4; k++) { ctx.beginPath(); ctx.moveTo(0, h * k / 4); ctx.lineTo(w, h * k / 4); ctx.stroke(); }
  }

  function fillRate(s) {
    // 最近 60 秒窗口按 12 个 5 秒桶均摊，避免轮询增量重复累加
    var per = (s.rate_60s || 0) / 12;
    var enc = (s.crypto_recent || 0) / 12;
    for (var i = 0; i < 12; i++) { RATE[i] = per; RATE_ENC[i] = enc; }
  }

  function renderStats(s) {
    $('ver').textContent = s.service || '—';
    $('c-uptime').textContent = uptime(s.uptime);
    $('c-live').textContent = s.tcp_connections != null ? s.tcp_connections : (s.live || 0);
    $('c-known').textContent = '已注册 ' + (s.accounts || 0);
    $('c-total').textContent = s.messages || 0;
    $('c-pending').textContent = '待投递 ' + (s.queue_pending || 0);
    $('c-ok').textContent = s.delivery_ok != null ? s.delivery_ok : '—';
    $('c-fail').textContent = '失败 ' + (s.delivery_fail != null ? s.delivery_fail : '—');
    $('c-lat').textContent = 'EWMA ' + (s.ewma_ms != null ? Number(s.ewma_ms).toFixed(1) + ' ms' : '—');
    $('cfg-http').textContent = ':' + (s.http_port || 47832);
    $('cfg-tcp').textContent = ':' + (s.tcp_port || 47833);
    $('cfg-auth').textContent = s.auth ? '已启用' : '关闭（局域网模式）';
    $('cfg-ttl').textContent = (s.ttl_seconds || 0) + ' 秒';
    fillRate(s);
    drawChart();
  }

  function renderPeers(p) {
    var live = p.live || [], known = p.known || [];
    $('peer-count').textContent = live.length + ' 在线 / ' + known.length + ' 已注册';
    var ids = {};
    live.forEach(function (x) { ids[x.id] = 1; });
    var html = live.map(function (x) {
      return '<div class="item"><span class="t">● ' + esc(x.name || x.id) + '</span>'
           + '<div class="m">' + esc(x.id) + ' · ' + esc(x.ip || '') + '</div>'
           + '<div class="s">TCP 在线 · 最近 ' + ts(x.last_seen) + '</div></div>';
    }).join('');
    var off = known.filter(function (x) { return !ids[x.id]; }).map(function (x) {
      return '<div class="item"><span class="t" style="color:var(--muted)">○ ' + esc(x.name || x.id) + '</span>'
           + '<div class="m">' + esc(x.id) + '</div><div class="s">离线 · 最近 ' + ts(x.last_seen) + '</div></div>';
    }).join('');
    $('peers').innerHTML = (html + off) || '<div class="empty">暂无设备，等待 App 连接…</div>';
  }

  function renderMsgs(d) {
    var ms = (d.messages || []).slice().reverse().slice(0, 50);
    $('msgs').innerHTML = ms.map(function (m) {
      var enc = m.crypto && m.crypto !== 'none';
      return '<div class="item"><span class="t">' + esc(m.name || m.from_id || '?') + '</span>'
           + '<span class="s"> → ' + esc(m.to_id || '广播') + ' · ' + ts(m.ts || m.created_at) + '</span>'
           + '<span class="tag ' + (enc ? '' : 'plain') + '">' + (enc ? esc(m.crypto) : '明文/信封') + '</span>'
           + '<div class="m">' + preview(m.text, m.crypto) + '</div></div>';
    }).join('') || '<div class="empty">暂无消息</div>';
  }

  function renderLog(d) {
    var lines = d.lines || [];
    $('log').textContent = lines.slice(-120).join('\n') || '（空）';
    $('log').scrollTop = $('log').scrollHeight;
  }

  function refresh() {
    if (!$('auto').checked) return;
    setState(true, '同步中…');
    Promise.all([get('/api/stats'), get('/api/peers'),
                 get('/api/messages?peer=&limit=50'), get('/api/log')])
      .then(function (r) {
        renderStats(r[0]); renderPeers(r[1]); renderMsgs(r[2]); renderLog(r[3]);
        drawChart(); setState(true, '运行中');
      })
      .catch(function (e) { setState(false, String(e.message || e)); });
  }

  $('send').addEventListener('click', function () {
    var o = { from: $('f-from').value.trim(), name: $('f-name').value.trim(),
              to: $('f-to').value.trim(), text: $('f-text').value };
    if (!o.text) { $('send-tip').textContent = '请输入消息内容'; return; }
    post('/api/send', o).then(function (d) {
      $('send-tip').textContent = d.ok ? ('已发送 · ' + (d.forwarded || 0) + ' 个在线通道' + (d.queued ? '（含离线队列）' : '')) : '发送失败';
      if (d.ok) $('f-text').value = '';
      refresh();
    }).catch(function (e) { $('send-tip').textContent = '发送失败：' + e.message; });
  });

  $('save-ttl').addEventListener('click', function () {
    var v = parseInt($('ttl').value, 10);
    if (!v || v < 60) { $('ttl-tip').textContent = '至少 60 秒'; return; }
    post('/api/config', { ttl: v }).then(function (d) {
      $('ttl-tip').textContent = d.ok ? '已保存' : '保存失败';
      refresh();
    }).catch(function (e) { $('ttl-tip').textContent = '保存失败：' + e.message; });
  });

  window.addEventListener('resize', drawChart);
  drawChart(); refresh();
  setInterval(refresh, 2000);
  setInterval(function () { if (Date.now() - lastRateTs >= 5000) { lastRateTs = Date.now(); drawChart(); } }, 1000);
})();
