(() => {
  'use strict';

  // Shared by all pages, which hold their own texts; a guide has only some of the parts
  const root = document.documentElement;
  const COPIED = root.lang === 'de' ? 'Kopiert!' : 'Copied!';
  const byId = (id) => document.getElementById(id);

  /** One of several buttons is active. */
  function press(buttons, active) {
    buttons.forEach((b) => {
      b.classList.toggle('is-active', b === active);
      b.setAttribute('aria-pressed', String(b === active));
    });
  }

  // Theme; the first one is set in the head of the page
  byId('themeToggle').addEventListener('click', () => {
    root.dataset.theme = root.dataset.theme === 'dark' ? 'light' : 'dark';
    // Browsers that block site data throw on every access to localStorage
    try { localStorage.setItem('erm2-theme', root.dataset.theme); } catch { /* not remembered */ }
  });

  window.addEventListener('pointermove', (e) => {
    root.style.setProperty('--mx', `${e.clientX}px`);
    root.style.setProperty('--my', `${e.clientY}px`);
  }, { passive: true });

  // Screenshots
  const previewBtns = document.querySelectorAll('.tab-btn');
  previewBtns.forEach((btn) => btn.addEventListener('click', () => {
    press(previewBtns, btn);
    document.querySelectorAll('.preview-pane').forEach((p) => p.classList.toggle('is-active', p.id === `pane-${btn.dataset.preview}`));
  }));

  // SQL examples: exports of ERMaster2 (checked by SiteExamplesTest), colored here
  const TOKENS = /(\/\*[\s\S]*?\*\/)|('[^']*')|\b([A-Z][A-Z_]+)\b/g;
  document.querySelectorAll('.ddl-pane code').forEach((code) => {
    const sql = code.textContent;
    code.textContent = '';
    let end = 0;
    for (const m of sql.matchAll(TOKENS)) {
      const span = document.createElement('span');
      span.className = m[1] ? 'tok-cm' : m[2] ? 'tok-st' : 'tok-kw';
      span.textContent = m[0];
      code.append(sql.slice(end, m.index), span);
      end = m.index + m[0].length;
    }
    code.append(sql.slice(end));
  });

  const dialectBtns = document.querySelectorAll('.dialect-btn');
  dialectBtns.forEach((btn) => btn.addEventListener('click', () => {
    press(dialectBtns, btn);
    const id = `ddl-${btn.dataset.dialect}`;
    document.querySelectorAll('.ddl-pane').forEach((p) => p.classList.toggle('is-active', p.id === id));
    byId('ddlCopy').dataset.copyTarget = id;
  }));

  // Installation: the visitor's system first
  const osBtns = document.querySelectorAll('.os-btn');
  function selectOs(os) {
    press(osBtns, [...osBtns].find((b) => b.dataset.os === os));
    document.querySelectorAll('.os-panel').forEach((p) => p.classList.toggle('is-active', p.id === `os-${os}`));
  }
  osBtns.forEach((btn) => btn.addEventListener('click', () => selectOs(btn.dataset.os)));
  const ua = navigator.userAgent.toLowerCase();
  selectOs(ua.includes('windows') ? 'windows' : (ua.includes('mac') ? 'macos' : 'linux'));

  /** The code itself, without the line about the tested versions above it. */
  const copyTarget = (btn) => document.querySelector(`#${btn.dataset.copyTarget}:is(code), #${btn.dataset.copyTarget} code`);
  document.querySelectorAll('[data-copy-target]').forEach((btn) => btn.addEventListener('click', async () => {
    const label = btn.dataset.label ??= btn.textContent;
    try {
      await navigator.clipboard.writeText(copyTarget(btn).textContent.trim());
      btn.textContent = COPIED;
    } catch {
      // No access to the clipboard: select the text for Ctrl+C
      getSelection().selectAllChildren(copyTarget(btn));
      btn.textContent = 'Ctrl+C';
    }
    setTimeout(() => { btn.textContent = label; }, 1500);
  }));

  // SQL to diagram: the text waits in the browser's storage for this tab, where the web editor picks it up; it is never part of an address
  const sqlForm = byId('sqlForm');
  if (sqlForm) {
    const sqlText = byId('sqlText');
    byId('sqlExample').addEventListener('click', () => {
      sqlText.value = byId('sqlExampleText').content.textContent;
      byId('sqlDatabase').value = '';
      preload();
    });
    sqlForm.addEventListener('submit', (e) => {
      e.preventDefault();
      byId('sqlFailed').hidden = true;
      if (!sqlText.value.trim()) { sqlText.focus(); return; }
      try {
        sessionStorage.setItem('ermaster2.sql', sqlText.value);
      } catch {
        // Too long (more than about 5 million characters), or site data is blocked
        byId('sqlFailed').hidden = false;
        return;
      }
      const database = byId('sqlDatabase').value;
      location.href = `${sqlForm.getAttribute('action')}?sql${database && `&database=${database}`}`;
    });

    // Back from the editor: not every browser keeps the text
    window.addEventListener('pageshow', (e) => {
      if (!e.persisted && performance.getEntriesByType('navigation')[0]?.type !== 'back_forward') return;
      try { sqlText.value ||= sessionStorage.getItem('ermaster2.sql') ?? ''; } catch { /* site data is blocked */ }
    });

    // The editor is large on a first visit: load it while the visitor is busy with the text. Its script names the other files
    let preloaded = false;
    async function preload() {
      if (preloaded || navigator.connection?.saveData) return;
      preloaded = true;
      try {
        const base = new URL(sqlForm.getAttribute('action'), location.href);
        const script = await (await fetch(new URL('ermaster2-viewer.js', base))).text();
        for (const file of new Set(script.match(/\b[0-9a-f]{16,}\.wasm/g))) await (await fetch(new URL(file, base))).arrayBuffer();
      } catch { /* the editor loads it itself */ }
    }
    sqlText.addEventListener('focus', preload);

    // The queries that read a schema (#244) are files, tested in the databases; the shown one is loaded when it is needed
    const sqlQuery = byId('sqlQuery');
    const queryDatabase = byId('queryDatabase');
    async function showQuery() {
      const database = queryDatabase.value;
      const file = new URL(`../queries/${database}.sql`, new URL(sqlForm.getAttribute('action'), location.href));
      byId('queryFile').href = file;
      byId('queryHints').querySelectorAll('p').forEach((p) => { p.hidden = p.dataset.query !== database; });
      const text = await fetch(file).then((r) => (r.ok ? r.text() : ''), () => '');
      // The visitor may have chosen another one meanwhile; without the text the file is left
      if (queryDatabase.value !== database) return;
      byId('queryText').textContent = text;
      byId('queryCopy').disabled = !text;
    }
    sqlQuery.addEventListener('toggle', () => { if (sqlQuery.open) showQuery(); });
    queryDatabase.addEventListener('change', showQuery);
    // The web editor links to them
    const openLinkedQuery = () => { if (location.hash === '#sqlQuery') sqlQuery.open = true; };
    window.addEventListener('hashchange', openLinkedQuery);
    openLinkedQuery();
  }

  // Cards fade in. Only now hide them: without this script everything stays visible
  const io = new IntersectionObserver((entries) => {
    entries.forEach((entry) => {
      if (!entry.isIntersecting) return;
      io.unobserve(entry.target);
      entry.target.classList.add('is-visible');
      // Afterwards the card's own transitions apply again
      setTimeout(() => entry.target.classList.remove('reveal', 'is-visible'), 600);
    });
  }, { threshold: 0.1 });
  root.classList.add('fade');
  document.querySelectorAll('.reveal').forEach((el) => io.observe(el));

  fetch('https://api.github.com/repos/retsb/ermaster2/releases/latest', { headers: { Accept: 'application/vnd.github+json' } })
    .then((r) => (r.ok ? r.json() : null))
    .then((data) => { if (data?.tag_name) byId('releaseBadgeText').textContent = `${data.tag_name} · Apache 2.0`; })
    .catch(() => {});

  // The diagram at the top. It has a size of its own and is scaled to the page, so that the tables never overlap;
  // narrow screens get a layout with two columns. The wide layout is also in the HTML, for pages without JavaScript.
  const LAYOUTS = {
    wide: { w: 614, h: 326, at: { customer: [12, 14], orders: [206, 14], item: [438, 14], product: [438, 196], review: [160, 186] } },
    narrow: { w: 400, h: 432, at: { customer: [8, 10], orders: [204, 10], item: [228, 162], product: [228, 312], review: [8, 218] } }
  };
  const EDGES = [
    { one: 'customer', many: 'orders' },
    { one: 'orders', many: 'item' },
    { one: 'product', many: 'item' },
    { one: 'customer', many: 'review', ai: true },
    { one: 'product', many: 'review', ai: true }
  ];
  const canvas = byId('erCanvas');
  if (!canvas) return; // only the start pages have it
  const stage = byId('erStage');
  const svg = byId('erEdges');
  const tables = [...stage.querySelectorAll('.er-table')];
  let layout = null;
  let scale = 1;
  let aiState = 'idle'; // idle, preview or kept

  function fit() {
    const width = canvas.clientWidth;
    const next = width < 480 ? LAYOUTS.narrow : LAYOUTS.wide;
    if (next !== layout) {
      layout = next;
      tables.forEach((t) => {
        const [x, y] = layout.at[t.id.slice(4)];
        t.style.left = `${x}px`;
        t.style.top = `${y}px`;
      });
      stage.style.width = `${layout.w}px`;
      stage.style.height = `${layout.h}px`;
      svg.setAttribute('viewBox', `0 0 ${layout.w} ${layout.h}`);
    }
    scale = Math.min(1.25, width / layout.w);
    stage.style.transform = `translateX(${(width - layout.w * scale) / 2}px) scale(${scale})`;
    canvas.style.height = `${layout.h * scale}px`;
    drawEdges();
  }

  function moveTo(t, x, y) {
    t.style.left = `${Math.min(layout.w - t.offsetWidth - 4, Math.max(4, x))}px`;
    t.style.top = `${Math.min(layout.h - t.offsetHeight - 4, Math.max(4, y))}px`;
    drawEdges();
  }

  /** Line from the table on the "one" side to the "many" side, with the marks of the crow's foot notation. */
  function edgePath(a, b) {
    const dx = b.offsetLeft + b.offsetWidth / 2 - a.offsetLeft - a.offsetWidth / 2;
    const dy = b.offsetTop + b.offsetHeight / 2 - a.offsetTop - a.offsetHeight / 2;
    const gapX = dx > 0 ? b.offsetLeft - a.offsetLeft - a.offsetWidth : a.offsetLeft - b.offsetLeft - b.offsetWidth;
    const gapY = dy > 0 ? b.offsetTop - a.offsetTop - a.offsetHeight : a.offsetTop - b.offsetTop - b.offsetHeight;
    const across = gapX >= gapY;
    const dir = (across ? dx : dy) >= 0 ? 1 : -1;
    // u runs along the line, v across it
    const start = (t, end) => (across ? t.offsetLeft : t.offsetTop) + (end ? (across ? t.offsetWidth : t.offsetHeight) : 0);
    const mid = (t) => (across ? t.offsetTop + t.offsetHeight / 2 : t.offsetLeft + t.offsetWidth / 2);
    const p = (u, v) => (across ? `${u} ${v}` : `${v} ${u}`);
    const u1 = start(a, dir > 0), u2 = start(b, dir < 0), v1 = mid(a), v2 = mid(b), um = (u1 + u2) / 2;
    const line = `M ${p(u1, v1)} L ${p(um, v1)} L ${p(um, v2)} L ${p(u2, v2)}`;
    const one = [6, 10].map((d) => `M ${p(u1 + dir * d, v1 - 5)} L ${p(u1 + dir * d, v1 + 5)}`).join(' ');
    const foot = `M ${p(u2, v2 - 6)} L ${p(u2 - dir * 11, v2)} L ${p(u2, v2 + 6)}`;
    const [cx, cy] = p(u2 - dir * 14.5, v2).split(' ');
    return { line, marks: `${one} ${foot}`, cx, cy };
  }

  function drawEdges() {
    svg.innerHTML = EDGES.filter((e) => !e.ai || aiState !== 'idle').map((e) => {
      const { line, marks, cx, cy } = edgePath(byId(`tbl-${e.one}`), byId(`tbl-${e.many}`));
      return `<g class="er-edge${e.ai && aiState === 'preview' ? ' is-new' : ''}"><path d="${line}" /><path d="${marks}" /><circle cx="${cx}" cy="${cy}" r="3.5" /></g>`;
    }).join('');
  }

  tables.forEach((t) => {
    let from = null;
    t.addEventListener('pointerdown', (e) => {
      from = { x: e.clientX, y: e.clientY, left: t.offsetLeft, top: t.offsetTop };
      t.setPointerCapture(e.pointerId);
    });
    t.addEventListener('pointermove', (e) => {
      if (from) moveTo(t, from.left + (e.clientX - from.x) / scale, from.top + (e.clientY - from.y) / scale);
    });
    const stop = () => { from = null; };
    t.addEventListener('pointerup', stop);
    t.addEventListener('pointercancel', stop);
    t.addEventListener('keydown', (e) => {
      const step = { ArrowLeft: [-8, 0], ArrowRight: [8, 0], ArrowUp: [0, -8], ArrowDown: [0, 8] }[e.key];
      if (!step) return;
      e.preventDefault();
      moveTo(t, t.offsetLeft + step[0], t.offsetTop + step[1]);
    });
  });

  function setAi(state) {
    aiState = state;
    byId('tbl-review').classList.toggle('is-hidden', state === 'idle');
    byId('tbl-review').classList.toggle('is-highlighted', state === 'preview');
    byId('mcpBar').hidden = state !== 'preview';
    byId('canvasHint').hidden = state === 'preview';
    byId('simulateMcpBtn').disabled = state !== 'idle';
    byId('aiStatus').textContent = state === 'preview' ? document.querySelector('.mcp-bar-text').textContent : '';
    // The button just pressed is hidden or disabled now: move the focus on
    byId({ preview: 'mcpKeepBtn', kept: 'tbl-review', idle: 'simulateMcpBtn' }[state]).focus({ preventScroll: true });
    drawEdges();
  }
  byId('simulateMcpBtn').addEventListener('click', () => setAi('preview'));
  byId('mcpKeepBtn').addEventListener('click', () => setAi('kept'));
  byId('mcpUndoBtn').addEventListener('click', () => setAi('idle'));
  window.addEventListener('resize', fit);
  fit();
})();
