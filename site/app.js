(() => {
  'use strict';

  // Copied from docs/images/ when the website is put together (.github/workflows/pages.yml)
  const SCREENSHOTS = {
    dark: 'assets/readme-dark.png',
    light: 'assets/readme-light.png'
  };

  const I18N = {
    en: {
      pageTitle: 'ERMaster2 — Modern ER Diagram Editor with MCP',
      'nav.features': 'Features',
      'nav.demo': 'Demo',
      'nav.dialects': 'Databases',
      'nav.quickstart': 'Quickstart',
      'nav.docs': 'Docs',
      'hero.title': 'ER diagrams without clutter — <span class="gradient-text">built for real databases &amp; AI.</span>',
      'hero.subtitle': 'A fast, standalone desktop editor inspired by classic ERMaster. Full native support for 7 relational databases, Git-friendly .erm2 files, and live AI collaboration via MCP.',
      'hero.ctaDownload': 'Download Release',
      'hero.ctaViewer': 'Try Web Viewer',
      'hero.ctaGithub': 'GitHub Repo',
      'canvas.hint': '· drag the tables!',
      'canvas.aiBtn': 'Simulate AI (MCP)',
      'canvas.mcpSummary': '<strong>MCP:</strong> +1 table (review), +2 relations',
      'canvas.keep': 'Keep',
      'canvas.discard': 'Discard',
      'features.eyebrow': 'Core Ideas',
      'features.title': 'Built around three principles',
      'features.subtitle': 'Everything you loved about classic ERMaster — rewritten from scratch, clutter-free, and ready for modern databases and AI workflows.',
      'f1.title': 'Quick & uncluttered',
      'f1.body': 'Palette, canvas and an inline properties panel — edit tables directly without modal dialogs. Every change applies immediately and can be undone. Includes type completion, search, orthogonal routing, spreadsheet paste, alignment helpers, and one-click lint fixes.',
      'f1.li1': 'Light & dark mode',
      'f1.li2': 'EN & DE interface',
      'f1.li3': 'Copy/paste across models',
      'f1.li4': 'Keyboard-friendly',
      'f2.title': 'Design together with AI (MCP)',
      'f2.body': 'Ask Claude Code or any MCP client to add tables or FK indexes. Changes appear highlighted right on the canvas and group into a single undo step — keep or discard with one click.',
      'f2.note': 'Off by default · Localhost only · Token-protected · Headless stdio mode included.',
      'f3.title': 'Full database power',
      'f3.body': 'No lowest common denominator. Models keep native types, partial/expression/INCLUDE indexes, pgvector, STRICT tables, Oracle vector/bitmap, SQL Server extended properties, plus raw SQL passthrough for partitioning & EXCLUDE.',
      'f4.title': 'Git-friendly .erm2 format',
      'f4.body': 'Readable, diff-friendly JSON backed by a published JSON Schema. ERMaster2 notices external edits from git or AI tools, takes them over at once, highlighted, as one undo step.',
      'f5.title': 'Import, convert & export',
      'f5.body': 'Open classic .erm files (read-only), reverse-engineer live DBs or SQL dumps, convert models across all 7 dialects with a detailed report, and export DDL (with live preview), PNG or SVG.',
      'demo.eyebrow': 'Preview',
      'demo.title': 'See ERMaster2 in action',
      'demo.subtitle': 'Switch between the live dark/light app screenshot, the animated workflow tour, or launch the browser viewer directly.',
      'demo.tabShot': 'Screenshot (auto theme)',
      'demo.tabGif': 'Demo Tour',
      'demo.tabViewer': 'Web Viewer',
      'tour.s1': 'Create table',
      'tour.s2': 'Connect FK',
      'tour.s3': 'AI / MCP',
      'tour.s4': 'DDL Preview',
      'tour.toast': 'MCP: +1 table (review), +2 relations',
      'tour.propsTitle': 'Properties',
      'tour.columns': 'Columns',
      'tour.inlineTitle': 'No modal dialogs',
      'tour.inlineDesc': 'Instant apply · 1-click undo',
      'tour.ddlTitle': 'DDL Preview',
      'demo.viewerTitle': 'Share .erm2 diagrams with anyone',
      'demo.viewerDesc': 'Teammates without the desktop app can inspect your models right in the browser — also downloadable as a standalone static zip in every release.',
      'demo.viewerLaunch': 'Launch shop.erm2 Viewer',
      'demo.viewerZip': 'Download viewer zip',
      'dialects.eyebrow': 'Round-trip tested',
      'dialects.title': 'Real DDL for real databases',
      'dialects.subtitle': 'Generated DDL is verified against live database engines — reading the schema back produces the exact same model.',
      'quick.eyebrow': 'Quickstart',
      'quick.title': 'Up and running in a minute',
      'quick.subtitle': 'Every release package bundles its own Java runtime — nothing else to install.',
      'quick.linuxDesc': 'Download the .deb (Debian/Ubuntu) or .rpm (Fedora) from the latest release and install it:',
      'quick.winDesc': 'Download and run the .msi or .exe installer. It installs for the current user — no administrator rights required.',
      'quick.winNote': '<strong>Unsigned package:</strong> Windows SmartScreen may show a warning — click <em>More info</em> → <em>Run anyway</em>.',
      'quick.macDesc': 'Open the .dmg and drag ERMaster2 into your Applications folder.',
      'quick.macNote': '<strong>Unsigned package:</strong> Alternatively, open once, then go to <em>System Settings → Privacy &amp; Security → Open Anyway</em>.',
      'quick.verify': 'Verify downloads with SHA256SUMS.txt:',
      'quick.allDownloads': 'Go to Releases →',
      'links.eyebrow': 'Resources',
      'links.title': 'Docs, community & support',
      'l1.title': 'User Manual',
      'l1.desc': 'Full guide in English & German, including MCP setup.',
      'l2.title': 'Dialect Conversion',
      'l2.desc': 'How types, keys and names translate between databases.',
      'l3.title': '.erm2 Format & Schema',
      'l3.desc': 'JSON specification for Git workflows and AI tooling.',
      'l4.title': 'Releases & Changelog',
      'l4.desc': 'Installers for all platforms, viewer zip and SHA256 checksums.',
      'l5.title': 'Issues & Roadmap',
      'l5.desc': 'Report bugs, request features or check open tasks.',
      'l6.title': 'Sponsor ERMaster2',
      'l6.desc': 'Support ongoing open-source development on GitHub Sponsors.',
      'footer.disclaimer': 'Independent open-source project. Not affiliated with or maintained by the authors of the original Eclipse ERMaster plugin.',
      'common.copy': 'Copy',
      'common.copied': 'Copied!'
    },
    de: {
      pageTitle: 'ERMaster2 — Moderner ER-Diagramm-Editor mit MCP',
      'nav.features': 'Features',
      'nav.demo': 'Demo',
      'nav.dialects': 'Datenbanken',
      'nav.quickstart': 'Schnellstart',
      'nav.docs': 'Doku',
      'hero.title': 'ER-Diagramme ohne Ballast — <span class="gradient-text">für echte Datenbanken &amp; KI.</span>',
      'hero.subtitle': 'Ein schneller, eigenständiger Desktop-Editor inspiriert vom klassischen ERMaster. Volle Unterstützung für 7 relationale Datenbanken, Git-freundliche .erm2-Dateien und Live-Zusammenarbeit mit KI über MCP.',
      'hero.ctaDownload': 'Release herunterladen',
      'hero.ctaViewer': 'Web-Viewer testen',
      'hero.ctaGithub': 'GitHub-Repo',
      'canvas.hint': '· Tabellen verschieben!',
      'canvas.aiBtn': 'KI (MCP) simulieren',
      'canvas.mcpSummary': '<strong>MCP:</strong> +1 Tabelle (review), +2 Beziehungen',
      'canvas.keep': 'Behalten',
      'canvas.discard': 'Verwerfen',
      'features.eyebrow': 'Leitgedanken',
      'features.title': 'Auf drei Prinzipien aufgebaut',
      'features.subtitle': 'Alles, was am klassischen ERMaster Spaß gemacht hat — komplett neu entwickelt, aufgeräumt und bereit für moderne Datenbanken und KI-Workflows.',
      'f1.title': 'Schnell & aufgeräumt',
      'f1.body': 'Palette, Arbeitsfläche und direktes Eigenschaften-Panel statt modaler Dialoge. Jede Änderung wirkt sofort und lässt sich rückgängig machen. Inklusive Typ-Vervollständigung, Suche, orthogonalen Linien, Tabellenkalkulations-Paste und Ein-Klick-Fixes.',
      'f1.li1': 'Light- & Dark-Mode',
      'f1.li2': 'EN & DE Oberfläche',
      'f1.li3': 'Copy/Paste über Modelle',
      'f1.li4': 'Tastaturfreundlich',
      'f2.title': 'Gemeinsam mit KI (MCP)',
      'f2.body': 'Bitte Claude Code oder einen anderen MCP-Client um neue Tabellen oder FK-Indizes. Änderungen werden direkt im Diagramm hervorgehoben und als ein einzelner Undo-Schritt gebündelt — per Klick behalten oder verwerfen.',
      'f2.note': 'Standardmäßig aus · Nur localhost · Token-geschützt · Auch headless per stdio.',
      'f3.title': 'Alles, was deine DB kann',
      'f3.body': 'Kein kleinster gemeinsamer Nenner. Modelle behalten native Typen, partielle/Expression-/INCLUDE-Indizes, pgvector, STRICT-Tabellen, Oracle vector/bitmap, SQL-Server-Extended-Properties sowie rohes SQL für Partitionierung & EXCLUDE.',
      'f4.title': 'Git-freundliches .erm2-Format',
      'f4.body': 'Lesbares, diff-freundliches JSON mit veröffentlichtem JSON Schema. ERMaster2 erkennt externe Änderungen durch Git oder KI, übernimmt sie sofort als einen Undo-Schritt und hebt sie hervor.',
      'f5.title': 'Import, Konvertierung & Export',
      'f5.body': 'Öffnet alte .erm-Dateien (schreibgeschützt), liest laufende DBs oder SQL-Dumps ein, konvertiert Modelle zwischen allen 7 Dialekten inkl. Bericht und exportiert DDL (Live-Vorschau), PNG oder SVG.',
      'demo.eyebrow': 'Vorschau',
      'demo.title': 'ERMaster2 in Aktion',
      'demo.subtitle': 'Wechsle zwischen dem automatischen Dark/Light-Screenshot, der animierten Workflow-Tour oder starte direkt den Browser-Viewer.',
      'demo.tabShot': 'Screenshot (auto Theme)',
      'demo.tabGif': 'Demo-Tour',
      'demo.tabViewer': 'Web-Viewer',
      'tour.s1': 'Tabelle',
      'tour.s2': 'FK-Linie',
      'tour.s3': 'KI / MCP',
      'tour.s4': 'DDL-Vorschau',
      'tour.toast': 'MCP: +1 Tabelle (review), +2 Beziehungen',
      'tour.propsTitle': 'Eigenschaften',
      'tour.columns': 'Spalten',
      'tour.inlineTitle': 'Keine modalen Dialoge',
      'tour.inlineDesc': 'Sofort aktiv · 1-Klick-Undo',
      'tour.ddlTitle': 'DDL-Vorschau',
      'demo.viewerTitle': '.erm2-Diagramme einfach teilen',
      'demo.viewerDesc': 'Kolleginnen und Kollegen ohne Desktop-App können Modelle direkt im Browser ansehen — in jedem Release auch als statisches ZIP enthalten.',
      'demo.viewerLaunch': 'shop.erm2 im Viewer öffnen',
      'demo.viewerZip': 'Viewer-ZIP herunterladen',
      'dialects.eyebrow': 'Round-Trip-getestet',
      'dialects.title': 'Echtes DDL für echte Datenbanken',
      'dialects.subtitle': 'Das generierte DDL wird gegen echte Datenbank-Engines getestet — das Wiedereinlesen liefert exakt dasselbe Modell.',
      'quick.eyebrow': 'Schnellstart',
      'quick.title': 'In einer Minute startklar',
      'quick.subtitle': 'Jedes Release-Paket bringt eine eigene Java-Laufzeit mit — du musst nichts weiter installieren.',
      'quick.linuxDesc': 'Lade die .deb- (Debian/Ubuntu) oder .rpm-Datei (Fedora) aus dem neuesten Release herunter:',
      'quick.winDesc': 'Starte den .msi- oder .exe-Installer. Installation erfolgt für den aktuellen Benutzer ohne Admin-Rechte.',
      'quick.winNote': '<strong>Nicht signiertes Paket:</strong> Windows SmartScreen zeigt ggf. eine Warnung — auf <em>Weitere Informationen</em> → <em>Trotzdem ausführen</em> klicken.',
      'quick.macDesc': 'Öffne die .dmg-Datei und ziehe ERMaster2 in den Programme-Ordner.',
      'quick.macNote': '<strong>Nicht signiertes Paket:</strong> Alternativ einmal öffnen und dann unter <em>Systemeinstellungen → Datenschutz &amp; Sicherheit → Dennoch öffnen</em> erlauben.',
      'quick.verify': 'Downloads mit SHA256SUMS.txt prüfen:',
      'quick.allDownloads': 'Zu den Releases →',
      'links.eyebrow': 'Ressourcen',
      'links.title': 'Doku, Community & Support',
      'l1.title': 'Benutzerhandbuch',
      'l1.desc': 'Ausführliche Anleitung auf Deutsch & Englisch inkl. MCP-Setup.',
      'l2.title': 'Dialekt-Konvertierung',
      'l2.desc': 'Wie Typen, Schlüssel und Namen zwischen Datenbanken übersetzt werden.',
      'l3.title': '.erm2-Format & Schema',
      'l3.desc': 'JSON-Spezifikation für Git-Workflows und KI-Tools.',
      'l4.title': 'Releases & Changelog',
      'l4.desc': 'Installer für alle Systeme, Viewer-ZIP und SHA256-Prüfsummen.',
      'l5.title': 'Issues & Roadmap',
      'l5.desc': 'Fehler melden, Ideen vorschlagen oder offene Aufgaben ansehen.',
      'l6.title': 'ERMaster2 unterstützen',
      'l6.desc': 'Die Open-Source-Weiterentwicklung auf GitHub Sponsors fördern.',
      'footer.disclaimer': 'Unabhängiges Open-Source-Projekt. Nicht verbunden mit oder gepflegt von den Autoren des ursprünglichen Eclipse-ERMaster-Plugins.',
      'common.copy': 'Kopieren',
      'common.copied': 'Kopiert!'
    }
  };

  const DIALECTS = {
    postgres: {
      meta: { en: 'Tested against PostgreSQL 18 & 19', de: 'Getestet mit PostgreSQL 18 & 19' },
      code: `<span class="tok-cm">-- Native PostgreSQL features: identity, pgvector & partial index</span>
<span class="tok-kw">CREATE TABLE</span> product (
  id         <span class="tok-tp">bigint</span> <span class="tok-kw">GENERATED ALWAYS AS IDENTITY PRIMARY KEY</span>,
  sku        <span class="tok-tp">text</span> <span class="tok-kw">NOT NULL UNIQUE</span>,
  active     <span class="tok-tp">boolean</span> <span class="tok-kw">NOT NULL DEFAULT true</span>,
  embedding  <span class="tok-tp">vector(1536)</span>
);

<span class="tok-kw">CREATE INDEX</span> idx_product_active_sku
  <span class="tok-kw">ON</span> product (sku) <span class="tok-kw">INCLUDE</span> (id) <span class="tok-kw">WHERE</span> active;

<span class="tok-kw">CREATE INDEX</span> idx_product_embedding
  <span class="tok-kw">ON</span> product <span class="tok-kw">USING hnsw</span> (embedding vector_cosine_ops);`
    },
    mysql: {
      meta: { en: 'Tested against MySQL 8.4 & 9.7', de: 'Getestet mit MySQL 8.4 & 9.7' },
      code: `<span class="tok-cm">-- Native MySQL AUTO_INCREMENT, UNSIGNED & ENUM</span>
<span class="tok-kw">CREATE TABLE</span> product (
  id     <span class="tok-tp">BIGINT UNSIGNED</span> <span class="tok-kw">NOT NULL AUTO_INCREMENT PRIMARY KEY</span>,
  sku    <span class="tok-tp">VARCHAR(64)</span> <span class="tok-kw">NOT NULL UNIQUE</span>,
  status <span class="tok-tp">ENUM</span>(<span class="tok-st">'draft'</span>, <span class="tok-st">'active'</span>, <span class="tok-st">'archived'</span>) <span class="tok-kw">NOT NULL DEFAULT</span> <span class="tok-st">'active'</span>,
  price  <span class="tok-tp">DECIMAL(10, 2)</span> <span class="tok-kw">NOT NULL</span>
) <span class="tok-kw">ENGINE</span>=InnoDB;`
    },
    mariadb: {
      meta: { en: 'Tested against MariaDB 10.11 & 13.1', de: 'Getestet mit MariaDB 10.11 & 13.1' },
      code: `<span class="tok-cm">-- Native MariaDB types, AUTO_INCREMENT & engine options</span>
<span class="tok-kw">CREATE TABLE</span> product (
  id     <span class="tok-tp">BIGINT UNSIGNED</span> <span class="tok-kw">NOT NULL AUTO_INCREMENT PRIMARY KEY</span>,
  sku    <span class="tok-tp">VARCHAR(64)</span> <span class="tok-kw">NOT NULL UNIQUE</span>,
  tags   <span class="tok-tp">SET</span>(<span class="tok-st">'new'</span>, <span class="tok-st">'sale'</span>, <span class="tok-st">'featured'</span>),
  price  <span class="tok-tp">DECIMAL(10, 2)</span> <span class="tok-kw">NOT NULL</span>
) <span class="tok-kw">ENGINE</span>=InnoDB;`
    },
    sqlite: {
      meta: { en: 'Tested against SQLite (incl. STRICT & WITHOUT ROWID)', de: 'Getestet mit SQLite (inkl. STRICT & WITHOUT ROWID)' },
      code: `<span class="tok-cm">-- Strict SQLite table with explicit typing</span>
<span class="tok-kw">CREATE TABLE</span> product (
  id     <span class="tok-tp">INTEGER</span> <span class="tok-kw">PRIMARY KEY</span>,
  sku    <span class="tok-tp">TEXT</span> <span class="tok-kw">NOT NULL UNIQUE</span>,
  active <span class="tok-tp">INTEGER</span> <span class="tok-kw">NOT NULL DEFAULT 1</span>,
  price  <span class="tok-tp">REAL</span> <span class="tok-kw">NOT NULL</span>
) <span class="tok-kw">STRICT</span>;`
    },
    h2: {
      meta: { en: 'Tested against H2 2.3 & 2.5', de: 'Getestet mit H2 2.3 & 2.5' },
      code: `<span class="tok-cm">-- H2 arrays, enums & spatial indexes supported</span>
<span class="tok-kw">CREATE TABLE</span> product (
  id       <span class="tok-tp">BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY</span>,
  sku      <span class="tok-tp">VARCHAR(64)</span> <span class="tok-kw">NOT NULL UNIQUE</span>,
  labels   <span class="tok-tp">VARCHAR(32) ARRAY</span>,
  location <span class="tok-tp">GEOMETRY(POINT)</span>
);

<span class="tok-kw">CREATE SPATIAL INDEX</span> idx_product_loc <span class="tok-kw">ON</span> product (location);`
    },
    oracle: {
      meta: { en: 'Tested against Oracle Database Free 23ai & 26ai', de: 'Getestet mit Oracle Database Free 23ai & 26ai' },
      code: `<span class="tok-cm">-- Oracle VARCHAR2 CHAR semantics, IDENTITY & VECTOR</span>
<span class="tok-kw">CREATE TABLE</span> product (
  id        <span class="tok-tp">NUMBER(19)</span> <span class="tok-kw">GENERATED BY DEFAULT ON NULL AS IDENTITY PRIMARY KEY</span>,
  sku       <span class="tok-tp">VARCHAR2(64 CHAR)</span> <span class="tok-kw">NOT NULL UNIQUE</span>,
  active    <span class="tok-tp">NUMBER(1)</span> <span class="tok-kw">DEFAULT 1 NOT NULL</span>,
  embedding <span class="tok-tp">VECTOR(1536, FLOAT32)</span>
);

<span class="tok-kw">CREATE BITMAP INDEX</span> idx_product_active <span class="tok-kw">ON</span> product (active);`
    },
    mssql: {
      meta: { en: 'Tested against SQL Server 2019 & 2025', de: 'Getestet mit SQL Server 2019 & 2025' },
      code: `<span class="tok-cm">-- SQL Server IDENTITY, filtered INCLUDE index</span>
<span class="tok-kw">CREATE TABLE</span> dbo.product (
  id     <span class="tok-tp">BIGINT IDENTITY(1,1)</span> <span class="tok-kw">NOT NULL PRIMARY KEY</span>,
  sku    <span class="tok-tp">NVARCHAR(64)</span> <span class="tok-kw">NOT NULL UNIQUE</span>,
  notes  <span class="tok-tp">NVARCHAR(MAX)</span> <span class="tok-kw">NULL</span>,
  active <span class="tok-tp">BIT</span> <span class="tok-kw">NOT NULL DEFAULT 1</span>
);

<span class="tok-kw">CREATE INDEX</span> idx_product_active
  <span class="tok-kw">ON</span> dbo.product (sku) <span class="tok-kw">INCLUDE</span> (id) <span class="tok-kw">WHERE</span> active = 1;`
    }
  };

  // Browsers that block site data throw on every access to localStorage
  function load(key) { try { return localStorage.getItem(key); } catch { return null; } }
  function save(key, value) { try { localStorage.setItem(key, value); } catch { /* not remembered */ } }

  let currentLang = load('erm2-lang') || (navigator.language.toLowerCase().startsWith('de') ? 'de' : 'en');
  let currentTheme = load('erm2-theme') || (window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light');
  let currentDialect = 'postgres';
  let mcpState = 'idle';

  const root = document.documentElement;
  const screenshotImg = document.getElementById('appScreenshot');
  const langLabel = document.getElementById('langLabel');

  function applyTheme(theme) {
    currentTheme = theme;
    root.setAttribute('data-theme', theme);
    if (screenshotImg) screenshotImg.src = SCREENSHOTS[theme];
  }

  function applyLang(lang) {
    currentLang = lang;
    root.lang = lang;
    const dict = I18N[lang];
    document.title = dict.pageTitle;
    if (langLabel) langLabel.textContent = lang === 'en' ? 'DE' : 'EN';

    document.querySelectorAll('[data-i18n]').forEach((el) => {
      const key = el.getAttribute('data-i18n');
      if (dict[key]) el.textContent = dict[key];
    });
    document.querySelectorAll('[data-i18n-html]').forEach((el) => {
      const key = el.getAttribute('data-i18n-html');
      if (dict[key]) el.innerHTML = dict[key];
    });

    const manualLink = document.getElementById('manualLink');
    const convLink = document.getElementById('conversionLink');
    if (manualLink) manualLink.href = `https://github.com/retsb/ermaster2/blob/develop/docs/${lang === 'de' ? 'manual.md' : 'manual.en.md'}`;
    if (convLink) convLink.href = `https://github.com/retsb/ermaster2/blob/develop/docs/${lang === 'de' ? 'conversion.md' : 'conversion.en.md'}`;

    renderDialect(currentDialect);
    drawEdges();
  }

  function renderDialect(dialect) {
    currentDialect = dialect;
    const entry = DIALECTS[dialect];
    if (!entry) return;
    document.getElementById('ddlOutput').innerHTML = entry.code;
    document.getElementById('dialectMeta').textContent = entry.meta[currentLang];
    document.querySelectorAll('.dialect-btn').forEach((btn) => {
      btn.classList.toggle('is-active', btn.dataset.dialect === dialect);
    });
  }

  document.getElementById('themeToggle').addEventListener('click', () => {
    applyTheme(currentTheme === 'dark' ? 'light' : 'dark');
    save('erm2-theme', currentTheme);
    drawEdges();
  });
  document.getElementById('langToggle').addEventListener('click', () => {
    applyLang(currentLang === 'en' ? 'de' : 'en');
    save('erm2-lang', currentLang);
  });

  window.addEventListener('pointermove', (e) => {
    root.style.setProperty('--mx', `${e.clientX}px`);
    root.style.setProperty('--my', `${e.clientY}px`);
  }, { passive: true });

  // Showcase tabs + Tour lifecycle
  const tourWrap = document.getElementById('tourWrap');
  const tourPlayBtn = document.getElementById('tourPlayBtn');
  const tourProgressBar = document.getElementById('tourProgressBar');
  const tourStepBtns = document.querySelectorAll('.tour-step-btn');
  const STEP_DURATION = 3000;
  let tourStep = 1;
  let tourPlaying = !window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  let tourTimer = null;

  function renderTourStep(step, restartBar = true) {
    tourStep = step;
    if (!tourWrap) return;
    tourWrap.dataset.step = String(step);
    tourWrap.dataset.playing = String(tourPlaying);
    tourStepBtns.forEach((b) => b.classList.toggle('is-active', Number(b.dataset.tourStep) === step));

    if (tourProgressBar && restartBar) {
      tourProgressBar.style.transition = 'none';
      tourProgressBar.style.width = '0%';
      void tourProgressBar.offsetWidth;
      if (tourPlaying) {
        tourProgressBar.style.transition = `width ${STEP_DURATION}ms linear`;
        tourProgressBar.style.width = '100%';
      }
    }
    if (tourPlayBtn) {
      tourPlayBtn.textContent = tourPlaying ? '❚❚' : '▶';
      tourPlayBtn.setAttribute('aria-label', tourPlaying ? 'Pause tour' : 'Play tour');
    }
  }

  function startTourLoop() {
    clearInterval(tourTimer);
    if (!tourPlaying || !tourWrap) return;
    renderTourStep(tourStep, true);
    tourTimer = setInterval(() => {
      renderTourStep(tourStep >= 4 ? 1 : tourStep + 1, true);
    }, STEP_DURATION);
  }

  function stopTourLoop() {
    clearInterval(tourTimer);
    tourTimer = null;
    if (tourProgressBar) {
      tourProgressBar.style.transition = 'none';
      tourProgressBar.style.width = '0%';
    }
  }

  if (tourWrap) {
    renderTourStep(tourPlaying ? 1 : 4, false);
    tourStepBtns.forEach((btn) => {
      btn.addEventListener('click', () => {
        renderTourStep(Number(btn.dataset.tourStep), true);
        if (tourPlaying) startTourLoop();
      });
    });
    if (tourPlayBtn) {
      tourPlayBtn.addEventListener('click', () => {
        tourPlaying = !tourPlaying;
        if (tourPlaying) startTourLoop();
        else {
          stopTourLoop();
          renderTourStep(tourStep, false);
        }
      });
    }
  }

  document.querySelectorAll('.tab-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      const target = btn.dataset.preview;
      document.querySelectorAll('.tab-btn').forEach((b) => {
        const active = b === btn;
        b.classList.toggle('is-active', active);
        b.setAttribute('aria-selected', String(active));
      });
      document.querySelectorAll('.preview-pane').forEach((pane) => {
        pane.classList.toggle('is-active', pane.id === `pane-${target}`);
      });
      if (target === 'gif') {
        if (tourPlaying) {
          tourStep = 1;
          startTourLoop();
        }
      } else {
        stopTourLoop();
      }
    });
  });

  // Dialect tabs
  document.querySelectorAll('.dialect-btn').forEach((btn) => {
    btn.addEventListener('click', () => renderDialect(btn.dataset.dialect));
  });

  // OS detection & tabs
  function selectOs(os) {
    document.querySelectorAll('.os-btn').forEach((b) => b.classList.toggle('is-active', b.dataset.os === os));
    document.querySelectorAll('.os-panel').forEach((p) => p.classList.toggle('is-active', p.id === `os-${os}`));
  }
  const ua = navigator.userAgent.toLowerCase();
  selectOs(ua.includes('win') ? 'windows' : (ua.includes('mac') ? 'macos' : 'linux'));
  document.querySelectorAll('.os-btn').forEach((btn) => {
    btn.addEventListener('click', () => selectOs(btn.dataset.os));
  });

  // Copy buttons
  document.querySelectorAll('.copy-btn[data-copy-target]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const target = document.getElementById(btn.dataset.copyTarget);
      if (!target) return;
      try {
        await navigator.clipboard.writeText(target.textContent.trim());
        btn.textContent = I18N[currentLang]['common.copied'];
        setTimeout(() => { btn.textContent = I18N[currentLang]['common.copy']; }, 1500);
      } catch {
        btn.textContent = 'Ctrl+C';
      }
    });
  });

  // Interactive ER Canvas + orthogonal SVG connectors
  const canvas = document.getElementById('erCanvas');
  const svg = document.getElementById('erEdges');
  const reviewTbl = document.getElementById('tbl-review');
  const mcpBar = document.getElementById('mcpBar');
  const mcpBtn = document.getElementById('simulateMcpBtn');
  const edges = [
    { from: 'tbl-customer', to: 'tbl-orders', ai: false },
    { from: 'tbl-orders', to: 'tbl-item', ai: false },
    { from: 'tbl-product', to: 'tbl-item', ai: false },
    { from: 'tbl-customer', to: 'tbl-review', ai: true },
    { from: 'tbl-product', to: 'tbl-review', ai: true }
  ];

  function positionInitialTables() {
    const cw = canvas.clientWidth;
    const ch = canvas.clientHeight;
    canvas.querySelectorAll('.er-table').forEach((tbl) => {
      const maxX = Math.max(8, cw - tbl.offsetWidth - 8);
      const maxY = Math.max(8, ch - tbl.offsetHeight - 8);
      tbl.style.left = `${Math.min(maxX, Math.max(8, cw * (parseFloat(tbl.dataset.x || '10') / 100)))}px`;
      tbl.style.top = `${Math.min(maxY, Math.max(8, ch * (parseFloat(tbl.dataset.y || '10') / 100)))}px`;
    });
  }

  function box(el) {
    return { x: el.offsetLeft, y: el.offsetTop, w: el.offsetWidth, h: el.offsetHeight, cx: el.offsetLeft + el.offsetWidth / 2, cy: el.offsetTop + el.offsetHeight / 2 };
  }

  function orthoPath(a, b) {
    if (Math.abs(b.cx - a.cx) >= Math.abs(b.cy - a.cy)) {
      const ltr = b.cx >= a.cx;
      const x1 = ltr ? a.x + a.w : a.x, x2 = ltr ? b.x : b.x + b.w;
      const mx = (x1 + x2) / 2, dir = ltr ? 1 : -1;
      return {
        d: `M ${x1} ${a.cy} L ${mx} ${a.cy} L ${mx} ${b.cy} L ${x2} ${b.cy}`,
        foot: `M ${x2} ${b.cy} L ${x2 - dir * 8} ${b.cy - 5} M ${x2} ${b.cy} L ${x2 - dir * 8} ${b.cy + 5}`
      };
    }
    const ttb = b.cy >= a.cy;
    const y1 = ttb ? a.y + a.h : a.y, y2 = ttb ? b.y : b.y + b.h;
    const my = (y1 + y2) / 2, dir = ttb ? 1 : -1;
    return {
      d: `M ${a.cx} ${y1} L ${a.cx} ${my} L ${b.cx} ${my} L ${b.cx} ${y2}`,
      foot: `M ${b.cx} ${y2} L ${b.cx - 5} ${y2 - dir * 8} M ${b.cx} ${y2} L ${b.cx + 5} ${y2 - dir * 8}`
    };
  }

  function drawEdges() {
    if (!canvas || !svg) return;
    svg.setAttribute('viewBox', `0 0 ${canvas.clientWidth} ${canvas.clientHeight}`);
    const out = [];
    for (const edge of edges) {
      if (edge.ai && mcpState === 'idle') continue;
      const elA = document.getElementById(edge.from);
      const elB = document.getElementById(edge.to);
      if (!elA || !elB) continue;
      const { d, foot } = orthoPath(box(elA), box(elB));
      const isHighlighted = edge.ai && mcpState === 'preview';
      const stroke = isHighlighted ? '#10b981' : (currentTheme === 'dark' ? '#64748b' : '#94a3b8');
      const dash = isHighlighted ? ' stroke-dasharray="6 4"' : '';
      const width = isHighlighted ? '2.5' : '1.75';
      out.push(`<path d="${d}" fill="none" stroke="${stroke}" stroke-width="${width}"${dash} stroke-linecap="round" stroke-linejoin="round" />`);
      out.push(`<path d="${foot}" fill="none" stroke="${stroke}" stroke-width="${width}" stroke-linecap="round" />`);
    }
    svg.innerHTML = out.join('');
  }

  canvas.querySelectorAll('.er-table').forEach((tbl) => {
    let dragging = false, startX = 0, startY = 0, origL = 0, origT = 0;
    tbl.addEventListener('pointerdown', (e) => {
      dragging = true; startX = e.clientX; startY = e.clientY;
      origL = tbl.offsetLeft; origT = tbl.offsetTop;
      tbl.setPointerCapture(e.pointerId);
    });
    tbl.addEventListener('pointermove', (e) => {
      if (!dragging) return;
      const maxX = Math.max(6, canvas.clientWidth - tbl.offsetWidth - 6);
      const maxY = Math.max(6, canvas.clientHeight - tbl.offsetHeight - 6);
      tbl.style.left = `${Math.min(maxX, Math.max(6, origL + (e.clientX - startX)))}px`;
      tbl.style.top = `${Math.min(maxY, Math.max(6, origT + (e.clientY - startY)))}px`;
      drawEdges();
    });
    const stop = () => { dragging = false; };
    tbl.addEventListener('pointerup', stop);
    tbl.addEventListener('pointercancel', stop);
  });

  function setMcpState(next) {
    mcpState = next;
    reviewTbl.classList.toggle('is-hidden', next === 'idle');
    reviewTbl.classList.toggle('is-highlighted', next === 'preview');
    mcpBar.classList.toggle('is-hidden', next !== 'preview');
    drawEdges();
  }
  mcpBtn.addEventListener('click', () => setMcpState('preview'));
  document.getElementById('mcpKeepBtn').addEventListener('click', () => setMcpState('kept'));
  document.getElementById('mcpUndoBtn').addEventListener('click', () => setMcpState('idle'));

  window.addEventListener('resize', () => { positionInitialTables(); drawEdges(); });

  const io = new IntersectionObserver((entries) => {
    entries.forEach((entry) => {
      if (entry.isIntersecting) { entry.target.classList.add('is-visible'); io.unobserve(entry.target); }
    });
  }, { threshold: 0.1 });
  // Only now hide what fades in: without this script everything stays visible
  root.classList.add('js');
  document.querySelectorAll('.reveal').forEach((el) => io.observe(el));

  fetch('https://api.github.com/repos/retsb/ermaster2/releases/latest', {
    headers: { Accept: 'application/vnd.github+json' }
  })
    .then((r) => (r.ok ? r.json() : null))
    .then((data) => {
      if (data && data.tag_name) document.getElementById('releaseBadgeText').textContent = `${data.tag_name} · Apache 2.0`;
    })
    .catch(() => {});

  applyTheme(currentTheme);
  positionInitialTables();
  applyLang(currentLang);
})();
