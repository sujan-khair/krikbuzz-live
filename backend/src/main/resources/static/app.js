(() => {
  'use strict';

  const MATCH_ID = 'demo';
  const CACHE_KEY_SCORECARD = 'krikbuzz_cached_scorecard_v1';
  const STORAGE_TOKEN = 'krikbuzz_token';
  const STORAGE_USER = 'krikbuzz_user';

  let state = {
    token: localStorage.getItem(STORAGE_TOKEN) || null,
    user: JSON.parse(localStorage.getItem(STORAGE_USER) || 'null'),
    lastSeq: 0,
    scorecard: null,
    activeScorecardInn: 1,
    balls: [],
    seenSeqs: new Set(),
    ws: null,
    reconnectTimer: null,
    reconnectAttempt: 0,
    notificationsEnabled: false,
    ttsEnabled: false,
    soundEnabled: false,
    commentaryLang: localStorage.getItem('krikbuzz_lang') || 'en-IN',
    authMode: 'login'
  };

  const $ = (id) => document.getElementById(id);

  const LANG_LABELS = {
    'en-IN': 'English',
    'hi-IN': 'हिंदी',
    'mr-IN': 'मराठी'
  };

  function welcomePhrase(lang) {
    if (lang === 'hi-IN') return 'हिंदी लाइव कमेंट्री शुरू हो गई है।';
    if (lang === 'mr-IN') return 'मराठी लाईव्ह समालोचन सुरू झाले आहे.';
    return 'Live English commentary enabled.';
  }

  function formatBallCommentary(b, lang) {
    if (!b) return '';
    if (lang !== 'hi-IN' && lang !== 'mr-IN') {
      return b.commentary || '';
    }
    const bowler = b.bowler || '';
    const batter = b.batter || '';
    const dismissed = b.dismissedPlayer || batter;
    const over = b.overLabel ? `${b.overLabel}` : '';
    const total = (b.totalRuns !== undefined && b.totalRuns !== null) ? b.totalRuns : null;
    const extra = (b.extraType || '').toUpperCase();
    const runs = Number(b.runsBat || 0);

    if (lang === 'hi-IN') {
      if (b.wicket) {
        return `विकेट! ${bowler} ने ${dismissed} को आउट किया। ${over ? `ओवर ${over}। ` : ''}${total !== null ? `कुल स्कोर ${total} रन।` : ''}`.trim();
      }
      if (extra === 'WD' || extra === 'WIDE') {
        return `वाइड गेंद, ${bowler} की दिशा भटकी गेंद। 1 अतिरिक्त रन।`;
      }
      if (extra === 'NB' || extra === 'NOBALL' || extra === 'NO_BALL') {
        return `नो बॉल! ${batter} ने ${runs} रन बनाए, अगली गेंद फ्री हिट होगी।`;
      }
      if (runs === 6) {
        return `शानदार छक्का! ${bowler} की गेंद पर ${batter} का जबरदस्त प्रहार, सीधे सीमा रेखा के बाहर छह रन!`;
      }
      if (runs === 4) {
        return `चौका! ${batter} ने ${bowler} की गेंद को शानदार तरीके से सीमा रेखा के पार भेजा, चार रन!`;
      }
      if (runs === 0) {
        return `डॉट बॉल। ${bowler} ने ${batter} को अच्छी गेंद डाली, कोई रन नहीं।`;
      }
      if (runs === 1) {
        return `${batter} ने 1 रन लिया और स्ट्राइक बदली।`;
      }
      return `${bowler} की गेंद पर ${batter} ने ${runs} रन बटोरे।`;
    }

    // Marathi (mr-IN)
    if (b.wicket) {
      return `विकेट! ${bowler} ने ${dismissed} ला बाद केले! ${over ? `षटक ${over}. ` : ''}${total !== null ? `एकूण धावसंख्या ${total}.` : ''}`.trim();
    }
    if (extra === 'WD' || extra === 'WIDE') {
      return `वाईड चेंडू, ${bowler} कडून अतिरिक्त धाव मिळाली.`;
    }
    if (extra === 'NB' || extra === 'NOBALL' || extra === 'NO_BALL') {
      return `नो बॉल! ${batter} ने ${runs} धावा घेतल्या, पुढचा चेंडू फ्री हिट असेल.`;
    }
    if (runs === 6) {
      return `षटकार! ${bowler} च्या चेंडूवर ${batter} चा खणखणीत फटका, चेंडू थेट सीमारेषेपार सहा धावा!`;
    }
    if (runs === 4) {
      return `चौकार! ${batter} ने ${bowler} च्या चेंडूवर सुरेख फटका मारला, चार धावा!`;
    }
    if (runs === 0) {
      return `निर्धाव चेंडू. ${bowler} ने ${batter} ला अचूक चेंडू टाकला, धाव नाही.`;
    }
    if (runs === 1) {
      return `${batter} ने 1 धाव घेतली आणि स्ट्राईक बदलला.`;
    }
    return `${bowler} च्या चेंडूवर ${batter} ने ${runs} धावा काढल्या.`;
  }

  function pickVoice(lang) {
    if (!('speechSynthesis' in window)) return null;
    const voices = window.speechSynthesis.getVoices() || [];
    if (!voices.length) return null;
    const target = (lang || 'en-IN').toLowerCase();
    const prefix = target.split('-')[0];
    return (
      voices.find((v) => (v.lang || '').toLowerCase() === target) ||
      voices.find((v) => (v.lang || '').toLowerCase().startsWith(prefix + '-')) ||
      voices.find((v) => (v.lang || '').toLowerCase().startsWith(prefix)) ||
      (prefix === 'en' ? voices.find((v) => (v.lang || '').toLowerCase().startsWith('en')) : null) ||
      null
    );
  }

  function speakText(text, lang) {
    if (!text || !('speechSynthesis' in window)) return;
    try {
      const synth = window.speechSynthesis;
      if (synth.paused) synth.resume();
      if (synth.speaking || synth.pending) synth.cancel();
      const targetLang = lang || state.commentaryLang || 'en-IN';
      const utter = new SpeechSynthesisUtterance(text);
      utter.lang = targetLang;
      const voice = pickVoice(targetLang);
      if (voice) utter.voice = voice;
      utter.rate = 0.98;
      utter.volume = 1.0;
      synth.speak(utter);
    } catch (_) {}
  }

  function syncVoiceButtons() {
    const soundBtn = $('sound-btn');
    if (soundBtn) {
      soundBtn.innerHTML = state.ttsEnabled
        ? '🔊 <span class="comm-label">Commentary ON</span>'
        : '🔇 <span class="comm-label">Commentary</span>';
      soundBtn.style.borderColor = state.ttsEnabled ? '#10b981' : '';
      soundBtn.classList.toggle('is-on', state.ttsEnabled);
    }
    const ttsBtn = $('tts-toggle');
    if (ttsBtn) {
      ttsBtn.textContent = state.ttsEnabled ? '🔊' : '🔇';
      ttsBtn.style.borderColor = state.ttsEnabled ? '#10b981' : '';
    }
  }

  // Register PWA Service Worker for offline scorecard
  if ('serviceWorker' in navigator) {
    navigator.serviceWorker.register('/sw.js').catch(() => {});
  }

  // Offline / Online awareness
  function updateNetworkBanner() {
    $('offline-banner').classList.toggle('hidden', navigator.onLine);
  }
  window.addEventListener('online', () => {
    updateNetworkBanner();
    connectWebSocket();
  });
  window.addEventListener('offline', updateNetworkBanner);
  updateNetworkBanner();

  // Load cached scorecard immediately for instant offline-first paint
  try {
    const cached = localStorage.getItem(CACHE_KEY_SCORECARD);
    if (cached) {
      state.scorecard = JSON.parse(cached);
      renderScorecard(state.scorecard);
    }
  } catch (_) {}

  // API helper with Bearer JWT auth
  async function api(path, opts = {}) {
    const headers = { 'Content-Type': 'application/json', ...(opts.headers || {}) };
    if (state.token) headers['Authorization'] = `Bearer ${state.token}`;
    const res = await fetch(path, { ...opts, headers });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) {
      const err = new Error(data.error || `HTTP ${res.status}`);
      err.status = res.status;
      err.data = data;
      throw err;
    }
    return data;
  }

  // WebSocket connection with ?matchId=demo&since=<lastSeq> replay
  function setConnStatus(status, label) {
    const pill = $('conn-pill');
    pill.className = `pill pill-${status}`;
    $('conn-label').textContent = label;
  }

  function connectWebSocket() {
    if (state.ws && (state.ws.readyState === WebSocket.OPEN || state.ws.readyState === WebSocket.CONNECTING)) {
      return;
    }
    const proto = location.protocol === 'https:' ? 'wss:' : 'ws:';
    const wsUrl = `${proto}//${location.host}/ws?matchId=${encodeURIComponent(MATCH_ID)}&since=${state.lastSeq}`;
    setConnStatus('connecting', state.lastSeq > 0 ? `Syncing >#${state.lastSeq}` : 'Connecting');

    const ws = new WebSocket(wsUrl);
    state.ws = ws;

    ws.onopen = () => {
      state.reconnectAttempt = 0;
      setConnStatus('live', 'LIVE');
    };

    ws.onmessage = (evt) => {
      try {
        const msg = JSON.parse(evt.data);
        handleWsEvent(msg);
      } catch (_) {}
    };

    ws.onclose = () => {
      state.ws = null;
      setConnStatus('offline', 'Reconnecting');
      const delay = Math.min(8000, 1000 * Math.pow(1.4, state.reconnectAttempt++));
      clearTimeout(state.reconnectTimer);
      state.reconnectTimer = setTimeout(connectWebSocket, delay);
    };

    ws.onerror = () => {
      try { ws.close(); } catch (_) {}
    };
  }

  function handleWsEvent(msg) {
    if (msg.type === 'snapshot' && msg.scorecard) {
      state.scorecard = msg.scorecard;
      saveScorecardCache(msg.scorecard);
      renderScorecard(msg.scorecard);
      if (msg.replayedCount > 0) {
        flashToast(`Synced ${msg.replayedCount} missed ball(s)`, 'four');
      }
      return;
    }

    if (msg.type === 'ball') {
      const seq = msg.seq;
      if (state.seenSeqs.has(seq)) return; // client-side idempotency safety
      state.seenSeqs.add(seq);
      if (seq > state.lastSeq) state.lastSeq = seq;
      $('seq-chip').textContent = `seq #${state.lastSeq}`;

      const ball = msg.ball;
      if (ball) {
        state.balls.unshift(ball);
        if (state.balls.length > 80) state.balls.pop();
        renderBallFeed();

        if (!msg.replay) {
          if (state.ttsEnabled) {
            speakText(formatBallCommentary(ball, state.commentaryLang), state.commentaryLang);
          }
          if (ball.wicket) {
            flashToast(`WICKET! ${ball.dismissedPlayer || ball.batter}`, 'wicket');
            sendWicketNotification(ball);
            playStadiumSound('wicket');
          } else if (ball.runsBat === 6) {
            flashToast(`SIX! ${ball.batter}`, 'six');
            playStadiumSound('six');
          } else if (ball.runsBat === 4) {
            flashToast(`FOUR! ${ball.batter}`, 'four');
            playStadiumSound('four');
          }
        }
      }

      if (msg.scorecard) {
        state.scorecard = msg.scorecard;
        saveScorecardCache(msg.scorecard);
        renderScorecard(msg.scorecard);
      }
      return;
    }

    if (msg.type === 'commentary_update') {
      const target = state.balls.find((b) => b.seq === msg.seq);
      if (target) {
        target.commentary = msg.commentary;
        target.aiGenerated = true;
        renderBallFeed();
      }
      return;
    }

    if (msg.type === 'chat' && msg.message) {
      appendChatMessage(msg.message);
      return;
    }

    if (msg.type === 'leaderboard' && msg.leaderboard) {
      renderLeaderboard(msg.leaderboard);
      if (msg.scoredCount > 0) {
        flashToast(`Over ${msg.over} scored (${msg.actualRuns} runs → ${msg.actualBucket})`, 'four');
      }
      return;
    }

    if (msg.type === 'innings_summary' && msg.summary) {
      loadScorecardAndRest();
    }
  }

  function saveScorecardCache(sc) {
    try { localStorage.setItem(CACHE_KEY_SCORECARD, JSON.stringify(sc)); } catch (_) {}
  }

  // Rendering functions
  function renderScorecard(sc) {
    if (!sc) return;
    $('match-title').textContent = sc.title;
    $('match-venue').textContent = sc.venue;
    $('overs-limit').textContent = sc.oversLimit;
    $('seq-chip').textContent = `seq #${Math.max(state.lastSeq, sc.lastSeq || 0)}`;
    $('match-status-text').textContent = sc.status === 'COMPLETED' ? 'RESULT' : 'LIVE';

    const inn = sc.currentInnings === 2 ? sc.innings2 : sc.innings1;
    $('active-team-name').textContent = inn.battingTeam;
    $('active-score').textContent = `${inn.runs}/${inn.wickets}`;
    $('active-overs').textContent = inn.overs;
    $('active-crr').textContent = Number(inn.runRate).toFixed(2);

    const targetEl = $('target-meta');
    if (sc.target != null) {
      targetEl.classList.remove('hidden');
      targetEl.innerHTML = sc.resultText
        ? `<strong>${escapeHtml(sc.resultText)}</strong>`
        : `Need <strong>${sc.runsNeeded}</strong> in <strong>${sc.ballsRemaining}b</strong> (RRR <strong>${Number(sc.requiredRunRate || 0).toFixed(2)}</strong>)`;
    } else {
      targetEl.classList.add('hidden');
    }

    $('inn1-mini').textContent = `${sc.teamAShort}: ${sc.innings1.runs}/${sc.innings1.wickets} (${sc.innings1.overs})`;
    $('inn2-mini').textContent = sc.innings2.legalBalls > 0 || sc.currentInnings === 2
      ? `${sc.teamBShort}: ${sc.innings2.runs}/${sc.innings2.wickets} (${sc.innings2.overs})`
      : `${sc.teamBShort}: Yet to bat`;
    $('partnership-mini').textContent = `Partnership: ${sc.partnershipRuns} (${sc.partnershipBalls})`;

    $('striker-name').textContent = sc.striker || '—';
    $('nonstriker-name').textContent = sc.nonStriker || '—';
    $('bowler-name').textContent = sc.currentBowler || '—';

    // Recent balls ticker
    const ticker = $('recent-ticker');
    ticker.innerHTML = '';
    (inn.recentBalls || []).forEach((badge) => {
      const span = document.createElement('span');
      span.className = `ball-badge b-${badge}`;
      span.textContent = badge;
      ticker.appendChild(span);
    });

    // Prediction over label
    const nextOver = sc.nextPredictableOver || (sc.currentOverNum + 1);
    $('predict-over-label').textContent = `Innings ${sc.currentInnings}, Over ${Math.min(nextOver, sc.oversLimit)}`;

    // Pause button text for admin
    if ($('pause-btn')) {
      $('pause-btn').textContent = sc.simulatorPaused ? 'Resume' : 'Pause';
    }

    // G2 Innings summaries
    const sumSec = $('summary-section');
    if (sc.summaries && sc.summaries.length > 0) {
      sumSec.classList.remove('hidden');
      sumSec.innerHTML = sc.summaries.map((s) => `
        <h3>🤖 Innings ${s.innings} AI Summary — ${escapeHtml(s.headline)}</h3>
        <ul>${(s.highlights || []).map((h) => `<li>${escapeHtml(h)}</li>`).join('')}</ul>
      `).join('');
    } else {
      sumSec.classList.add('hidden');
    }

    renderWinProbability(sc);
    renderManhattanChart(sc);
    renderScorecardTables(sc);
  }

  function renderScorecardTables(sc) {
    const inn = state.activeScorecardInn === 2 ? sc.innings2 : sc.innings1;
    if (!inn || (inn.batters.length === 0 && inn.bowlers.length === 0)) {
      $('scorecard-tables').innerHTML = `<div class="empty-state">Innings ${state.activeScorecardInn} hasn't started yet.</div>`;
      return;
    }
    const batRows = inn.batters.map((b) => `
      <tr>
        <td><strong>${escapeHtml(b.name)}</strong><div style="font-size:0.68rem;color:#94a3b8">${escapeHtml(b.dismissal)}</div></td>
        <td class="num"><strong>${b.runs}</strong></td>
        <td class="num">${b.balls}</td>
        <td class="num">${b.fours}/${b.sixes}</td>
        <td class="num">${Number(b.strikeRate).toFixed(1)}</td>
      </tr>
    `).join('');

    const bowlRows = inn.bowlers.map((bw) => `
      <tr>
        <td><strong>${escapeHtml(bw.name)}</strong></td>
        <td class="num">${bw.overs}</td>
        <td class="num">${bw.runsConceded}</td>
        <td class="num"><strong>${bw.wickets}</strong></td>
        <td class="num">${Number(bw.economy).toFixed(1)}</td>
      </tr>
    `).join('');

    const fowHtml = inn.fallOfWickets.length
      ? `<div class="sub-header">Fall of Wickets</div><div style="color:#cbd5e1">${inn.fallOfWickets.map(escapeHtml).join(' · ')}</div>`
      : '';

    $('scorecard-tables').innerHTML = `
      <table class="sc-table">
        <thead><tr><th>Batter</th><th class="num">R</th><th class="num">B</th><th class="num">4/6</th><th class="num">SR</th></tr></thead>
        <tbody>${batRows}</tbody>
      </table>
      <table class="sc-table">
        <thead><tr><th>Bowler</th><th class="num">O</th><th class="num">R</th><th class="num">W</th><th class="num">ECON</th></tr></thead>
        <tbody>${bowlRows}</tbody>
      </table>
      ${fowHtml}
    `;
  }

  function renderBallFeed() {
    const el = $('ball-feed');
    if (state.balls.length === 0) {
      el.innerHTML = '<div class="empty-state">Waiting for the next delivery...</div>';
      return;
    }
    el.innerHTML = state.balls.slice(0, 40).map((b) => `
      <div class="ball-row">
        <span class="ball-badge b-${escapeHtml(b.badge)}">${escapeHtml(b.badge)}</span>
        <div style="flex:1">
          <div class="ball-meta">${escapeHtml(b.overLabel)} · ${escapeHtml(b.bowler)} to ${escapeHtml(b.batter)} · #${b.seq}
            ${b.aiGenerated ? '<span class="ball-ai">AI</span>' : ''}
          </div>
          <div class="ball-text">${escapeHtml(formatBallCommentary(b, state.commentaryLang))}</div>
        </div>
      </div>
    `).join('');
  }

  function renderLeaderboard(entries) {
    const el = $('leaderboard-list');
    if (!entries || entries.length === 0) {
      el.innerHTML = '<div class="empty-state">No predictions scored yet. Predict the next over!</div>';
      return;
    }
    el.innerHTML = entries.map((e) => `
      <div class="lb-row">
        <div>
          <strong>#${e.rank} ${escapeHtml(e.userName)}</strong>
          <div style="font-size:0.68rem;color:#94a3b8">${e.exactHits} exact · ${e.adjacentHits} close · ${e.totalPredictions} picks</div>
        </div>
        <div class="lb-pts">${e.totalPoints} pts</div>
      </div>
    `).join('');
  }

  function appendChatMessage(m) {
    const feed = $('chat-feed');
    const empty = feed.querySelector('.empty-state');
    if (empty) empty.remove();
    const div = document.createElement('div');
    div.className = 'chat-msg';
    const roleClass = m.userRole === 'admin' ? 'chat-role-admin' : '';
    div.innerHTML = `<span class="chat-user ${roleClass}">${escapeHtml(m.userName)}${m.userRole === 'admin' ? ' ★' : ''}:</span>${escapeHtml(m.text)}`;
    feed.appendChild(div);
    feed.scrollTop = feed.scrollHeight;
  }

  function flashToast(text, kind) {
    const el = $('event-flash');
    el.textContent = text;
    el.className = `event-flash ${kind}`;
    clearTimeout(flashToast._t);
    flashToast._t = setTimeout(() => el.classList.add('hidden'), 2400);
  }

  function sendWicketNotification(ball) {
    if (!state.notificationsEnabled || !('Notification' in window) || Notification.permission !== 'granted') return;
    const title = 'WICKET! — Krikbuzz Live';
    const opts = {
      body: `${ball.bowler} gets ${ball.dismissedPlayer || ball.batter} on ${ball.overLabel}!`,
      icon: '/icon.svg',
      badge: '/icon.svg',
      tag: `wicket-${ball.seq}`,
      data: { url: '/' }
    };
    if ('serviceWorker' in navigator) {
      navigator.serviceWorker.ready
        .then((reg) => reg.showNotification(title, opts))
        .catch(() => { try { new Notification(title, opts); } catch (_) {} });
    } else {
      try { new Notification(title, opts); } catch (_) {}
    }
  }

  // Keyboard shortcut: press '/' outside inputs to jump straight to "Ask the match"
  document.addEventListener('keydown', (e) => {
    if (e.key === '/' && !['INPUT', 'TEXTAREA'].includes((document.activeElement || {}).tagName)) {
      const askEl = $('ask-input');
      if (askEl) {
        e.preventDefault();
        askEl.focus();
      }
    }
  });

  function escapeHtml(s) {
    return String(s ?? '').replace(/[&<>"']/g, (c) => (
      { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]
    ));
  }

  // Initial REST hydration
  async function loadScorecardAndRest() {
    try {
      const [sc, lb, chat] = await Promise.all([
        api(`/api/matches/${MATCH_ID}`),
        api(`/api/matches/${MATCH_ID}/leaderboard`),
        api(`/api/matches/${MATCH_ID}/chat`)
      ]);
      state.scorecard = sc;
      saveScorecardCache(sc);
      renderScorecard(sc);
      renderLeaderboard(lb.leaderboard);
      $('chat-feed').innerHTML = '';
      if (chat.messages.length === 0) {
        $('chat-feed').innerHTML = '<div class="empty-state">Start the stadium buzz!</div>';
      } else {
        chat.messages.forEach(appendChatMessage);
      }
    } catch (_) {}
  }

  // Auth UI
  function refreshAuthUI() {
    const btn = $('auth-btn');
    const adminStrip = $('admin-strip');
    if (state.user) {
      btn.textContent = `${state.user.name.split(' ')[0]} · Out`;
      adminStrip.classList.toggle('hidden', state.user.role !== 'admin');
    } else {
      btn.textContent = 'Sign In';
      adminStrip.classList.add('hidden');
    }
  }

  function openAuthModal() { $('auth-modal').classList.remove('hidden'); }
  function closeAuthModal() { $('auth-modal').classList.add('hidden'); $('auth-error').classList.add('hidden'); }

  $('auth-btn').addEventListener('click', () => {
    if (state.user) {
      state.token = null;
      state.user = null;
      localStorage.removeItem(STORAGE_TOKEN);
      localStorage.removeItem(STORAGE_USER);
      refreshAuthUI();
      flashToast('Signed out', 'four');
    } else {
      openAuthModal();
    }
  });
  $('auth-close').addEventListener('click', closeAuthModal);
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape') closeAuthModal(); });

  $('tab-login').addEventListener('click', () => {
    state.authMode = 'login';
    $('tab-login').classList.add('active'); $('tab-signup').classList.remove('active');
    $('name-field').classList.add('hidden');
    $('auth-submit').textContent = 'Log In';
    $('auth-modal-title').textContent = 'Log in to Krikbuzz Live';
  });
  $('tab-signup').addEventListener('click', () => {
    state.authMode = 'signup';
    $('tab-signup').classList.add('active'); $('tab-login').classList.remove('active');
    $('name-field').classList.remove('hidden');
    $('auth-submit').textContent = 'Create Fan Account';
    $('auth-modal-title').textContent = 'Join Krikbuzz Live';
  });

  $('auth-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    $('auth-error').classList.add('hidden');
    const email = $('auth-email').value.trim();
    const password = $('auth-password').value;
    const name = $('auth-name').value.trim();
    try {
      const data = state.authMode === 'signup'
        ? await api('/api/auth/signup', { method: 'POST', body: JSON.stringify({ email, password, name }) })
        : await api('/api/auth/login', { method: 'POST', body: JSON.stringify({ email, password }) });
      state.token = data.token;
      state.user = data.user;
      localStorage.setItem(STORAGE_TOKEN, data.token);
      localStorage.setItem(STORAGE_USER, JSON.stringify(data.user));
      refreshAuthUI();
      closeAuthModal();
      flashToast(`Welcome, ${data.user.name}!`, 'four');
    } catch (err) {
      $('auth-error').textContent = err.message;
      $('auth-error').classList.remove('hidden');
    }
  });

  // Predictions
  document.querySelectorAll('.bucket-btn').forEach((btn) => {
    btn.addEventListener('click', async () => {
      if (!state.user) { openAuthModal(); return; }
      const bucket = btn.dataset.bucket;
      const sc = state.scorecard;
      if (!sc) return;
      const over = Math.min(sc.nextPredictableOver || (sc.currentOverNum + 1), sc.oversLimit);
      try {
        await api(`/api/matches/${MATCH_ID}/predictions`, {
          method: 'POST',
          body: JSON.stringify({ innings: sc.currentInnings, over, bucket })
        });
        document.querySelectorAll('.bucket-btn').forEach((b) => b.classList.remove('selected'));
        btn.classList.add('selected');
        $('predict-status').className = 'status-msg';
        $('predict-status').textContent = `Locked in "${bucket}" for Innings ${sc.currentInnings}, Over ${over}!`;
      } catch (err) {
        $('predict-status').className = 'status-msg error';
        $('predict-status').textContent = err.message;
      }
    });
  });

  // Chat
  $('chat-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    if (!state.user) { openAuthModal(); return; }
    const input = $('chat-input');
    const text = input.value.trim();
    if (!text) return;
    $('chat-error').classList.add('hidden');
    try {
      await api(`/api/matches/${MATCH_ID}/chat`, { method: 'POST', body: JSON.stringify({ text }) });
      input.value = '';
    } catch (err) {
      $('chat-error').textContent = err.status === 422
        ? `Moderated (422): ${err.message}`
        : err.message;
      $('chat-error').classList.remove('hidden');
    }
  });

  // Ask the Match + Voice Bonus
  async function submitQuestion(q) {
    const box = $('ask-answer');
    box.classList.remove('hidden', 'refused');
    box.textContent = 'Checking verified match data...';
    try {
      const res = await api(`/api/matches/${MATCH_ID}/ask`, {
        method: 'POST',
        body: JSON.stringify({ question: q })
      });
      box.classList.toggle('refused', Boolean(res.refused));
      box.innerHTML = `
        <div>${escapeHtml(res.answer)}</div>
        <div class="ask-meta">${res.refused ? 'Guardrail refusal' : 'Grounded in live DB'} · model: ${escapeHtml(res.model || 'engine')}</div>
      `;
      if (state.ttsEnabled) {
        speakText(res.answer, state.commentaryLang);
      }
    } catch (err) {
      box.classList.add('refused');
      box.textContent = err.message;
    }
  }

  $('ask-form').addEventListener('submit', (e) => {
    e.preventDefault();
    const q = $('ask-input').value.trim();
    if (q) submitQuestion(q);
  });
  document.querySelectorAll('.prompt-chip').forEach((c) => {
    c.addEventListener('click', () => {
      $('ask-input').value = c.dataset.q;
      submitQuestion(c.dataset.q);
    });
  });

  // Voice Ask (Web Speech API)
  $('mic-btn').addEventListener('click', () => {
    const SpeechRec = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SpeechRec) {
      flashToast('Voice recognition not supported in this browser', 'six');
      return;
    }
    const rec = new SpeechRec();
    rec.lang = 'en-IN';
    rec.interimResults = false;
    $('mic-btn').textContent = '🔴';
    rec.onresult = (e) => {
      const transcript = e.results[0][0].transcript;
      $('ask-input').value = transcript;
      submitQuestion(transcript);
    };
    rec.onend = () => { $('mic-btn').textContent = '🎤'; };
    rec.onerror = () => { $('mic-btn').textContent = '🎤'; };
    rec.start();
  });

  $('tts-toggle').addEventListener('click', () => {
    state.ttsEnabled = !state.ttsEnabled;
    state.soundEnabled = state.ttsEnabled;
    syncVoiceButtons();
    if (state.ttsEnabled) {
      speakText(welcomePhrase(state.commentaryLang), state.commentaryLang);
    } else if ('speechSynthesis' in window) {
      window.speechSynthesis.cancel();
    }
  });

  // Wicket Push Notifications Toggle (Bonus)
  $('notify-btn').addEventListener('click', async () => {
    if (!('Notification' in window)) {
      flashToast('Browser notifications unavailable', 'six');
      return;
    }
    if (Notification.permission === 'default') {
      await Notification.requestPermission();
    }
    state.notificationsEnabled = Notification.permission === 'granted' && !state.notificationsEnabled;
    $('notify-btn').style.borderColor = state.notificationsEnabled ? '#10b981' : '';
    flashToast(state.notificationsEnabled ? 'Wicket alerts ON' : 'Wicket alerts OFF', 'four');
  });

  // Scorecard innings switch
  document.querySelectorAll('.seg-btn[data-inn]').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.activeScorecardInn = Number(btn.dataset.inn);
      document.querySelectorAll('.seg-btn[data-inn]').forEach((b) => b.classList.remove('active'));
      btn.classList.add('active');
      if (state.scorecard) renderScorecardTables(state.scorecard);
    });
  });

  // Admin simulator controls
  document.querySelectorAll('#admin-strip .chip-btn').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const body = {};
      if (btn.dataset.sim) {
        body.action = 'ball';
        body.outcome = btn.dataset.sim;
      } else if (btn.dataset.action === 'pause') {
        body.action = state.scorecard && state.scorecard.simulatorPaused ? 'resume' : 'pause';
      } else if (btn.dataset.action === 'reset') {
        body.action = 'reset';
      }
      try {
        await api(`/api/matches/${MATCH_ID}/simulate`, { method: 'POST', body: JSON.stringify(body) });
        if (body.action !== 'ball') loadScorecardAndRest();
      } catch (err) {
        flashToast(err.message, 'wicket');
      }
    });
  });

  // Mobile bottom tab navigation
  document.querySelectorAll('.bottom-nav .nav-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      const tab = btn.dataset.tab;
      document.querySelectorAll('.bottom-nav .nav-btn').forEach((b) => b.classList.remove('active'));
      btn.classList.add('active');
      document.querySelectorAll('[data-tab-panel]').forEach((panel) => {
        if (window.innerWidth < 960) {
          panel.classList.toggle('hidden-mobile', panel.dataset.tabPanel !== tab);
        }
      });
    });
  });


  // Live Web Audio Stadium FX (zero external files, works offline!)
  function playStadiumSound(kind) {
    if (!state.soundEnabled) return;
    try {
      const AudioCtx = window.AudioContext || window.webkitAudioContext;
      if (!AudioCtx) return;
      const ctx = new AudioCtx();
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.connect(gain);
      gain.connect(ctx.destination);
      if (kind === 'wicket') {
        osc.type = 'sawtooth';
        osc.frequency.setValueAtTime(520, ctx.currentTime);
        osc.frequency.exponentialRampToValueAtTime(160, ctx.currentTime + 0.35);
        gain.gain.setValueAtTime(0.14, ctx.currentTime);
        gain.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + 0.38);
        osc.start(); osc.stop(ctx.currentTime + 0.4);
      } else if (kind === 'six') {
        osc.type = 'triangle';
        osc.frequency.setValueAtTime(440, ctx.currentTime);
        osc.frequency.exponentialRampToValueAtTime(880, ctx.currentTime + 0.22);
        gain.gain.setValueAtTime(0.12, ctx.currentTime);
        gain.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + 0.26);
        osc.start(); osc.stop(ctx.currentTime + 0.28);
      } else {
        osc.type = 'sine';
        osc.frequency.setValueAtTime(587, ctx.currentTime);
        gain.gain.setValueAtTime(0.09, ctx.currentTime);
        gain.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + 0.16);
        osc.start(); osc.stop(ctx.currentTime + 0.18);
      }
    } catch (_) {}
  }

  // Deterministic Live Win Probability (based purely on stored match state)
  function renderWinProbability(sc) {
    const teamAEl = $('wp-team-a');
    const teamBEl = $('wp-team-b');
    const fill = $('wp-fill');
    const track = $('wp-track');
    if (!teamAEl || !fill) return;

    let probA = 50;
    const totalBalls = sc.oversLimit * 6;
    if (sc.status === 'COMPLETED') {
      if (sc.innings2.runs > sc.innings1.runs) probA = 0;
      else if (sc.innings1.runs > sc.innings2.runs) probA = 100;
      else probA = 50;
    } else if (sc.currentInnings === 1) {
      const inn1 = sc.innings1;
      const parRate = 9.0;
      const rateEdge = inn1.legalBalls > 0 ? (inn1.runRate - parRate) * 3.8 : 0;
      const wicketPenalty = inn1.wickets * 5.2;
      probA = Math.round(Math.max(12, Math.min(88, 50 + rateEdge - wicketPenalty)));
    } else {
      const inn2 = sc.innings2;
      const need = Math.max(0, sc.runsNeeded || 0);
      const rem = Math.max(1, sc.ballsRemaining || totalBalls);
      const rrr = (need * 6.0) / rem;
      const wktsLeft = 10 - inn2.wickets;
      const chaseAdvantage = (10.0 - rrr) * 5.5 + (wktsLeft - 5) * 3.0;
      const probB = Math.round(Math.max(5, Math.min(95, 50 + chaseAdvantage)));
      probA = 100 - probB;
    }
    const probB = 100 - probA;
    teamAEl.textContent = `${sc.teamAShort} ${probA}%`;
    teamBEl.textContent = `${sc.teamBShort} ${probB}%`;
    fill.style.width = `${probA}%`;
    track.setAttribute('aria-valuenow', String(probA));
  }

  // Live Runs-Per-Over Manhattan Chart computed from received deliveries
  function renderManhattanChart(sc) {
    const chart = $('manhattan-chart');
    const meta = $('manhattan-meta');
    if (!chart) return;
    const activeInn = sc.currentInnings || 1;
    meta.textContent = `Inn ${activeInn}`;

    const overMap = new Map();
    for (const b of state.balls) {
      if (b.cycleNumber === sc.cycleNumber && b.innings === activeInn) {
        const entry = overMap.get(b.overNum) || { runs: 0, wickets: 0 };
        entry.runs += b.totalRuns || 0;
        if (b.wicket) entry.wickets += 1;
        overMap.set(b.overNum, entry);
      }
    }

    if (overMap.size === 0) {
      chart.innerHTML = '<span class="mini-empty">Updates live every ball</span>';
      return;
    }

    const overs = Array.from(overMap.keys()).sort((a, b) => a - b);
    const maxRuns = Math.max(10, ...overs.map((o) => overMap.get(o).runs));

    chart.innerHTML = overs.map((ov) => {
      const d = overMap.get(ov);
      const pct = Math.max(10, Math.round((d.runs / maxRuns) * 100));
      const wClass = d.wickets > 0 ? 'has-wicket' : '';
      return `
        <div class="m-col" title="Over ${ov}: ${d.runs} runs, ${d.wickets} wicket(s)">
          <span class="m-val">${d.runs}</span>
          <div class="m-bar ${wClass}" style="height:${pct}%"></div>
          <span class="m-lbl">O${ov}</span>
        </div>`;
    }).join('');
  }

  // Language selector in header (English / Hindi / Marathi)
  const langSelect = $('lang-select');
  if (langSelect) {
    if (['en-IN', 'hi-IN', 'mr-IN'].includes(state.commentaryLang)) {
      langSelect.value = state.commentaryLang;
    } else {
      state.commentaryLang = 'en-IN';
      langSelect.value = 'en-IN';
    }
    langSelect.addEventListener('change', () => {
      state.commentaryLang = langSelect.value;
      localStorage.setItem('krikbuzz_lang', state.commentaryLang);
      renderBallFeed();
      flashToast(`Commentary: ${LANG_LABELS[state.commentaryLang] || 'English'}`, 'four');
      if (state.ttsEnabled) {
        speakText(welcomePhrase(state.commentaryLang), state.commentaryLang);
      }
    });
  }

  // Header Commentary voice + Audio FX toggle (synced with #tts-toggle)
  const soundBtn = $('sound-btn');
  if (soundBtn) {
    soundBtn.addEventListener('click', () => {
      state.ttsEnabled = !state.ttsEnabled;
      state.soundEnabled = state.ttsEnabled;
      syncVoiceButtons();
      if (state.ttsEnabled) {
        playStadiumSound('four');
        speakText(welcomePhrase(state.commentaryLang), state.commentaryLang);
        flashToast(`Voice Commentary ON (${LANG_LABELS[state.commentaryLang] || 'English'})`, 'four');
      } else {
        if ('speechSynthesis' in window) window.speechSynthesis.cancel();
        flashToast('Voice Commentary OFF', 'four');
      }
    });
  }
  syncVoiceButtons();

  // Live "Test Wicket Alert" demo button so judges can trigger notification + flash + sound on demand
  const testWicketBtn = $('test-wicket-btn');
  if (testWicketBtn) {
    testWicketBtn.addEventListener('click', async () => {
      if ('Notification' in window && Notification.permission === 'default') {
        await Notification.requestPermission().catch(() => {});
      }
      flashToast('WICKET ALERT TEST! Live Push Ready', 'wicket');
      playStadiumSound('wicket');
      if ('Notification' in window && Notification.permission === 'granted') {
        try {
          new Notification('WICKET! — Krikbuzz Live (Demo)', {
            body: 'Live wicket push notifications are active for this match!',
            icon: '/icon.svg'
          });
        } catch (_) {}
      }
    });
  }

  // Boot
  refreshAuthUI();
  loadScorecardAndRest();
  connectWebSocket();
})();
