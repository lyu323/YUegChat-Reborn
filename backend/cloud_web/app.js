/* YUegChat 云端数据中心 · 管理站点逻辑（零依赖，轮询 3s） */
(function () {
  'use strict';
  var $ = function (id) { return document.getElementById(id); };
  var token = new URLSearchParams(location.search).get('token') || '';
  var selected = null;

  function headers() {
    return token ? { 'X-YuegChat-Token': token, 'Content-Type': 'application/json' }
                 : { 'Content-Type': 'application/json' };
  }
  function get(path) {
    return fetch(path, { headers: headers() }).then(function (r) {
      if (!r.ok) throw new Error('HTTP ' + r.status); return r.json();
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
    return ('0' + (d.getMonth() + 1)).slice(-2) + '-' + ('0' + d.getDate()).slice(-2) + ' '
         + ('0' + d.getHours()).slice(-2) + ':' + ('0' + d.getMinutes()).slice(-2);
  }
  function size(b) {
    b = Number(b) || 0;
    return b < 1024 ? b + ' B' : b < 1048576 ? (b / 1024).toFixed(1) + ' KB' : (b / 1048576).toFixed(2) + ' MB';
  }
  function uptime(s) {
    s = Number(s) || 0;
    return s < 60 ? s + ' 秒' : s < 3600 ? Math.floor(s / 60) + ' 分' : Math.floor(s / 3600) + ' 时';
  }
  function setState(ok, msg) {
    var e = $('state'); e.className = 'badge ' + (ok ? 'ok' : 'bad');
    e.textContent = ok ? (msg || '运行中') : (msg || '连接失败');
  }

  function renderStats(s) {
    $('ver').textContent = s.service || '—';
    $('c-accounts').textContent = s.accounts || 0;
    $('c-snaps').textContent = s.snapshots || 0;
    $('c-recent').textContent = '近 24 小时 +' + (s.recent_24h || 0);
    $('c-size').textContent = size(s.bytes);
    $('c-max').textContent = '每账号保留 ' + (s.max_snapshots || 0) + ' 份';
    $('c-up').textContent = uptime(s.uptime);
    $('c-auth').textContent = s.auth ? 'token 鉴权已启用' : '局域网免鉴权';
    $('cfg-port').textContent = ':' + (s.http_port || 47834);
    $('cfg-max').textContent = (s.max_snapshots || 0) + ' 份';
    $('cfg-auth').textContent = s.auth ? '已启用' : '关闭（局域网模式）';
    var trend = s.trend || [], max = 1;
    trend.forEach(function (x) { if (x.n > max) max = x.n; });
    $('bars').innerHTML = trend.length ? trend.map(function (x) {
      return '<div class="bar" style="height:' + Math.max(3, (x.n / max) * 88) + 'px" title="' + esc(x.day) + '：' + x.n + ' 份"></div>';
    }).join('') : '<div class="empty" style="width:100%">暂无上传</div>';
    $('bar-labels').innerHTML = trend.map(function (x) { return '<span>' + esc(String(x.day).slice(5)) + '</span>'; }).join('');
    $('accounts').innerHTML = (s.by_account || []).map(function (x) {
      return '<div class="item"><span class="t">' + esc(x.account) + '</span>'
           + '<div class="s">' + x.n + ' 份快照 · 最近 ' + ts(x.last) + '</div></div>';
    }).join('') || '<div class="empty">暂无同步账号</div>';
  }

  function renderSnaps(d) {
    var items = d.items || [];
    $('snap-count').textContent = items.length + ' 份';
    $('snaps').innerHTML = items.map(function (x) {
      return '<div class="item snap' + (selected === String(x.id) ? ' sel' : '') + '" data-id="' + x.id + '" data-account="' + esc(x.account) + '">'
           + '<span class="t">#' + x.id + ' · ' + esc(x.account) + '</span>'
           + '<span class="pill' + (x.include_messages ? ' enc' : '') + '">' + (x.include_messages ? '含消息' : '设置/权益') + '</span>'
           + '<div class="s">' + ts(x.ts) + ' · ' + size(x.size) + ' · ' + esc(x.device || '') + ' · ' + esc(x.checksum || '') + '</div></div>';
    }).join('') || '<div class="empty">暂无快照，等 App 上传…</div>';
    Array.prototype.forEach.call($('snaps').querySelectorAll('.snap'), function (el) {
      el.addEventListener('click', function () { select(el.dataset.id, el.dataset.account); });
    });
  }

  function select(id, account) {
    selected = id;
    Array.prototype.forEach.call($('snaps').querySelectorAll('.snap'), function (el) {
      el.className = 'item snap' + (el.dataset.id === id ? ' sel' : '');
    });
    get('/api/cloud/snapshot?id=' + encodeURIComponent(id) + '&account=' + encodeURIComponent(account || ''))
      .then(function (d) {
        var s = d.snapshot || {};
        var brief = {
          app: s.app, account: s.account, device: s.device, ts: ts(s.ts),
          checksum: s.checksum, includeMessages: s.includeMessages,
          profile: s.profile, appearance: s.appearance,
          wallet: s.wallet ? { balance: s.wallet.balance, points: s.wallet.points,
                               bills: (s.wallet.bills || []).length } : null,
          member: s.member, chatSettings: (s.chatSettings || []).length,
          messageCount: (s.messages || []).length
        };
        $('detail').textContent = JSON.stringify(brief, null, 2);
        $('act-tip').textContent = '#' + id + ' 已选中';
      }).catch(function (e) { $('detail').textContent = '读取失败：' + e.message; });
  }

  function renderLog(d) {
    $('log').textContent = (d.lines || []).slice(-120).join('\n') || '（空）';
    $('log').scrollTop = $('log').scrollHeight;
  }

  function refresh() {
    if (!$('auto').checked) return;
    setState(true, '同步中…');
    Promise.all([get('/api/cloud/stats'), get('/api/cloud/history'), get('/api/cloud/log')])
      .then(function (r) {
        renderStats(r[0]); renderSnaps(r[1]); renderLog(r[2]); setState(true, '运行中');
      }).catch(function (e) { setState(false, String(e.message || e)); });
  }

  $('dl').addEventListener('click', function () {
    if (!selected) { $('act-tip').textContent = '请先选择快照'; return; }
    window.location.href = '/api/cloud/download?id=' + encodeURIComponent(selected);
    $('act-tip').textContent = '已开始下载';
  });
  $('del').addEventListener('click', function () {
    if (!selected) { $('act-tip').textContent = '请先选择快照'; return; }
    post('/api/cloud/delete', { id: selected }).then(function (d) {
      $('act-tip').textContent = d.ok ? '已删除 ' + d.removed + ' 份' : '删除失败';
      selected = null; $('detail').textContent = '选择一份快照查看内容…'; refresh();
    }).catch(function (e) { $('act-tip').textContent = '删除失败：' + e.message; });
  });
  $('save').addEventListener('click', function () {
    var v = parseInt($('maxn').value, 10);
    if (!v || v < 1) { $('save-tip').textContent = '范围 1 ~ 500'; return; }
    post('/api/cloud/config', { max_snapshots: v }).then(function (d) {
      $('save-tip').textContent = d.ok ? '已保存' : '保存失败'; refresh();
    }).catch(function (e) { $('save-tip').textContent = '保存失败：' + e.message; });
  });

  refresh(); setInterval(refresh, 3000);
})();
