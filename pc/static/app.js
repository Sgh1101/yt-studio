const state = {
  view: "browse",
  video: null,
  playlist: null,
  browseActive: null,
  searchItems: [],
  clipSeq: 0,
  clipCurrent: null,
  clipEnabled: true,
  mode: "audio",
  audioFormat: "mp3",
  videoFormat: "mp4",
  trimEnabled: false,
  startSec: 0,
  endSec: 0,
  player: null,
  ytApiReady: false,
  previewTimer: null,
  lastTasksJson: "",
  pollTimer: null,
  toastTimer: null,
  // Editor state
  editor: {
    file: null,
    outputMode: "video",
    trimEnabled: true,
    startSec: 0,
    endSec: 0,
    crop: "original",
    rotate: 0,
    mediaEl: null,
    previewTimer: null,
  },
};

const $ = (id) => document.getElementById(id);

window.onYouTubeIframeAPIReady = () => {
  state.ytApiReady = true;
  if (state.video && state.video.id) {
    mountYouTubePlayer(state.video.id);
  }
};

function showToast(msg) {
  const el = $("toast");
  el.textContent = msg;
  el.classList.remove("hidden");
  clearTimeout(state.toastTimer);
  state.toastTimer = setTimeout(() => el.classList.add("hidden"), 2400);
}

function formatSec(sec) {
  const s = Math.max(0, Math.floor(Number(sec) || 0));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const r = s % 60;
  if (h > 0) {
    return `${String(h).padStart(2, "0")}:${String(m).padStart(2, "0")}:${String(r).padStart(2, "0")}`;
  }
  return `${String(m).padStart(2, "0")}:${String(r).padStart(2, "0")}`;
}

function parseTimeStr(str) {
  const parts = String(str || "")
    .trim()
    .split(":")
    .map((p) => Number(p));
  if (parts.some((n) => Number.isNaN(n) || n < 0)) return null;
  if (parts.length === 1) return parts[0];
  if (parts.length === 2) return parts[0] * 60 + parts[1];
  if (parts.length === 3) return parts[0] * 3600 + parts[1] * 60 + parts[2];
  return null;
}

function formatBytes(bytes) {
  if (!bytes) return "";
  const units = ["B", "KB", "MB", "GB"];
  let val = bytes;
  let idx = 0;
  while (val >= 1024 && idx < units.length - 1) {
    val /= 1024;
    idx++;
  }
  return `${val.toFixed(idx === 0 ? 0 : 1)} ${units[idx]}`;
}

function escapeHtml(str) {
  return String(str || "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}

function showError(msg) {
  const el = $("urlError");
  if (!msg) {
    el.classList.add("hidden");
    el.textContent = "";
    return;
  }
  el.textContent = msg;
  el.classList.remove("hidden");
}

/* ==========================================================
   View & Download Mode Sync
   ========================================================== */
function switchView(view) {
  state.view = view;
  $("browseView").classList.toggle("hidden", view !== "browse");
  $("downloadView").classList.toggle("hidden", view !== "download");
  $("editorView").classList.toggle("hidden", view !== "editor");
  $("navBrowseBtn").classList.toggle("active", view === "browse");
  $("navDownloadBtn").classList.toggle("active", view === "download");
  $("navEditorBtn").classList.toggle("active", view === "editor");
  updateFabVisibility();
}

function getActiveQuickVideo() {
  if (state.view === "browse" && state.browseActive) return state.browseActive;
  if (state.view === "download" && state.video) {
    return {
      id: state.video.id,
      url: state.video.webpage_url,
      title: state.video.title,
      thumbnail: state.video.thumbnail,
      duration: state.video.duration,
      uploader: state.video.uploader,
    };
  }
  return state.browseActive || (state.video ? {
    id: state.video.id,
    url: state.video.webpage_url,
    title: state.video.title,
    thumbnail: state.video.thumbnail,
    duration: state.video.duration,
    uploader: state.video.uploader,
  } : null);
}

function updateFabVisibility() {
  const active = getActiveQuickVideo();
  const wrap = $("fabWrap");
  if (!active || state.view === "editor") {
    wrap.classList.add("hidden");
    $("fabMenu").classList.add("hidden");
    return;
  }
  wrap.classList.remove("hidden");
  $("fabVideoTitle").textContent = active.title || "선택한 영상";
}

async function quickDownloadItem(item, mode, format, quality) {
  if (!item || !item.url) return;
  try {
    const res = await fetch("/api/download", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        url: item.url,
        title: item.title || null,
        thumbnail: item.thumbnail || null,
        duration: item.duration || null,
        mode,
        format,
        quality,
        embed_thumbnail: true,
        embed_metadata: true,
      }),
    });
    if (!res.ok) {
      const err = await res.json();
      throw new Error(err.detail || "다운로드 시작 실패");
    }
    showToast(`${format.toUpperCase()} 다운로드를 시작했어요`);
    await refreshTasks(true);
  } catch (err) {
    showToast(err.message);
  }
}

function openItemForTrim(url) {
  $("fabMenu").classList.add("hidden");
  switchView("download");
  $("urlInput").value = url;
  analyzeUrl();
  window.scrollTo({ top: 0, behavior: "smooth" });
}

window.openItemForTrim = openItemForTrim;

/* ==========================================================
   In-App YouTube Search & Watch
   ========================================================== */
async function runYouTubeSearch(overrideQuery) {
  const q = (overrideQuery !== undefined ? overrideQuery : $("ytSearchInput").value).trim();
  if (!q) return;
  $("ytSearchInput").value = q;
  const errEl = $("searchError");
  errEl.classList.add("hidden");

  const btn = $("ytSearchBtn");
  btn.disabled = true;
  btn.textContent = "검색 중...";
  try {
    const res = await fetch("/api/search", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ query: q, limit: 12 }),
    });
    const data = await res.json();
    if (!res.ok) throw new Error(data.detail || "검색에 실패했어요.");
    state.searchItems = data.items || [];
    renderSearchResults(q, state.searchItems);
  } catch (err) {
    errEl.textContent = err.message;
    errEl.classList.remove("hidden");
  } finally {
    btn.disabled = false;
    btn.textContent = "검색";
  }
}

function playBrowseVideo(item) {
  state.browseActive = item;
  $("browsePlayerCard").classList.remove("hidden");
  $("browseIframe").src = `https://www.youtube.com/embed/${item.id}?autoplay=1&rel=0`;
  $("bpTitle").textContent = item.title;
  const parts = [item.uploader || "YouTube"];
  if (item.duration) parts.push(formatSec(item.duration));
  if (item.view_count) parts.push(`조회수 ${Number(item.view_count).toLocaleString()}회`);
  $("bpMeta").textContent = parts.join(" · ");
  updateFabVisibility();
  $("browsePlayerCard").scrollIntoView({ behavior: "smooth", block: "nearest" });
}

function renderSearchResults(query, items) {
  $("searchResultsSection").classList.remove("hidden");
  $("searchResultsTitle").textContent = `'${query}' 검색 결과`;
  $("searchCountBadge").textContent = items.length;
  const grid = $("searchResultsGrid");
  if (!items.length) {
    grid.innerHTML = '<div class="empty-state">검색 결과가 없어요. 다른 키워드로 찾아보세요.</div>';
    return;
  }
  grid.innerHTML = items
    .map(
      (it, idx) => `
      <div class="search-card">
        <div class="search-thumb-wrap" onclick="selectSearchItem(${idx})">
          <img src="${it.thumbnail}" alt="" loading="lazy" />
          ${it.duration ? `<span class="search-dur">${formatSec(it.duration)}</span>` : ""}
        </div>
        <div class="search-card-body">
          <div class="search-card-title" onclick="selectSearchItem(${idx})" title="${escapeHtml(it.title)}">${escapeHtml(it.title)}</div>
          <div class="search-card-meta">${escapeHtml(it.uploader)}</div>
          <div class="search-card-btns">
            <button class="tds-btn-weak-blue" onclick="quickSearchDl(${idx}, 'audio')">🎵 MP3</button>
            <button class="tds-btn-weak-sm" onclick="quickSearchDl(${idx}, 'video')">🎬 MP4</button>
            <button class="tds-btn-weak-sm" onclick="trimSearchItem(${idx})" title="구간 자르기">✂️</button>
          </div>
        </div>
      </div>
    `
    )
    .join("");
}

window.selectSearchItem = (idx) => {
  const item = state.searchItems[idx];
  if (item) playBrowseVideo(item);
};

window.quickSearchDl = (idx, mode) => {
  const item = state.searchItems[idx];
  if (!item) return;
  if (mode === "audio") quickDownloadItem(item, "audio", "mp3", "320");
  else quickDownloadItem(item, "video", "mp4", "1080");
};

window.trimSearchItem = (idx) => {
  const item = state.searchItems[idx];
  if (item) openItemForTrim(item.url);
};

/* ==========================================================
   Global Clipboard Auto-Detect Popup Sync
   ========================================================== */
function updateClipToggleUI() {
  const btn = $("clipWatchToggleBtn");
  btn.classList.toggle("active", state.clipEnabled);
  btn.textContent = state.clipEnabled ? "자동감지 ON" : "자동감지 OFF";
}

async function pollClipboard() {
  try {
    const res = await fetch("/api/clipboard/latest");
    const data = await res.json();
    state.clipEnabled = Boolean(data.enabled);
    updateClipToggleUI();

    const popup = $("clipPopup");
    if (data.enabled && data.url && data.seq > data.dismissed_seq) {
      state.clipSeq = data.seq;
      state.clipCurrent = data;
      $("clipTitle").textContent = data.title || data.url;
      const metaParts = [];
      if (data.uploader) metaParts.push(data.uploader);
      if (data.duration) metaParts.push(formatSec(data.duration));
      $("clipMeta").textContent = metaParts.join(" · ") || "유튜브 링크 감지됨";
      const thumb = $("clipThumb");
      if (data.thumbnail) {
        thumb.src = data.thumbnail;
        thumb.classList.remove("hidden");
      } else {
        thumb.classList.add("hidden");
      }
      popup.classList.remove("hidden");
    } else {
      popup.classList.add("hidden");
    }
  } catch (_) {}
  setTimeout(pollClipboard, 1200);
}

async function dismissClipPopup() {
  $("clipPopup").classList.add("hidden");
  await fetch("/api/clipboard/dismiss", { method: "POST" }).catch(() => {});
}

function setDownloadMode(mode) {
  state.mode = mode;
  document.querySelectorAll(".quick-mode-card").forEach((c) => {
    c.classList.toggle("active", c.dataset.mode === mode);
  });
  document.querySelectorAll("#videoWorkspace .seg-btn").forEach((t) => {
    t.classList.toggle("active", t.dataset.mode === mode);
  });
  $("audioOptions").classList.toggle("hidden", mode !== "audio");
  $("videoOptions").classList.toggle("hidden", mode !== "video");
  updateDownloadButtonText();
}

/* ==========================================================
   YouTube Download Workspace
   ========================================================== */
function mountYouTubePlayer(videoId) {
  const container = $("ytPlayerContainer");
  const thumb = $("fallbackThumb");
  if (!state.ytApiReady || !window.YT || !window.YT.Player || !videoId) {
    thumb.classList.remove("hidden");
    container.innerHTML = "";
    return;
  }
  thumb.classList.add("hidden");
  if (state.player && typeof state.player.cueVideoById === "function") {
    state.player.cueVideoById(videoId);
    return;
  }
  container.innerHTML = '<div id="ytInnerPlayer"></div>';
  state.player = new window.YT.Player("ytInnerPlayer", {
    videoId,
    playerVars: { rel: 0, modestbranding: 1 },
  });
}

function updateTrimUI() {
  const dur = state.video ? state.video.duration : 0;
  const start = Math.max(0, Math.min(state.startSec, dur));
  const end = Math.max(start, Math.min(state.endSec, dur));
  state.startSec = start;
  state.endSec = end;

  $("startRange").value = start;
  $("endRange").value = end;
  $("startTimeInput").value = formatSec(start);
  $("endTimeInput").value = formatSec(end);

  const pctStart = dur > 0 ? (start / dur) * 100 : 0;
  const pctEnd = dur > 0 ? (end / dur) * 100 : 100;
  $("rangeFill").style.left = `${pctStart}%`;
  $("rangeFill").style.width = `${Math.max(0, pctEnd - pctStart)}%`;

  $("clipLengthBadge").textContent = state.trimEnabled
    ? `${formatSec(end - start)} 구간`
    : `전체 ${formatSec(dur)}`;
  updateDownloadButtonText();
}

function updateDownloadButtonText() {
  const fmt = state.mode === "audio" ? state.audioFormat.toUpperCase() : state.videoFormat.toUpperCase();
  const trimTxt = state.trimEnabled ? " 구간" : "";
  $("downloadBtn").textContent = `${fmt}${trimTxt}으로 바로 받기`;
}

function renderVideoWorkspace(info) {
  state.video = info;
  state.playlist = null;
  $("playlistWorkspace").classList.add("hidden");
  $("videoWorkspace").classList.remove("hidden");

  $("videoTitle").textContent = info.title;
  $("videoUploader").textContent = info.uploader || "YouTube";
  $("videoDuration").textContent = formatSec(info.duration);
  if (info.view_count) {
    $("videoViews").textContent = `조회수 ${Number(info.view_count).toLocaleString()}회`;
    $("videoViewsWrap").classList.remove("hidden");
  } else {
    $("videoViewsWrap").classList.add("hidden");
  }

  $("fallbackThumb").src = info.thumbnail || "";
  mountYouTubePlayer(info.id);

  const vq = $("videoQualitySelect");
  vq.innerHTML = '<option value="best">최고 화질 (자동)</option>';
  (info.video_qualities || []).forEach((h) => {
    const label = h >= 2160 ? `${h}p · 4K` : h >= 1440 ? `${h}p · QHD` : h >= 1080 ? `${h}p · FHD` : `${h}p`;
    const opt = document.createElement("option");
    opt.value = String(h);
    opt.textContent = label;
    vq.appendChild(opt);
  });

  const sub = $("subtitleSelect");
  sub.innerHTML = '<option value="none">자막 없음</option>';
  (info.subtitles || []).forEach((s) => {
    const opt = document.createElement("option");
    opt.value = s.code;
    opt.textContent = s.label;
    sub.appendChild(opt);
  });

  const dur = Math.max(1, info.duration || 0);
  $("startRange").max = dur;
  $("endRange").max = dur;
  state.startSec = 0;
  state.endSec = dur;
  state.trimEnabled = false;
  $("trimToggle").checked = false;
  $("trimControls").classList.add("disabled");
  $("customFilenameInput").value = "";

  const chSec = $("chaptersSection");
  const chList = $("chaptersList");
  chList.innerHTML = "";
  if (info.chapters && info.chapters.length > 0) {
    chSec.classList.remove("hidden");
    info.chapters.forEach((ch) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "chapter-chip";
      btn.textContent = `${formatSec(ch.start_time)} ${ch.title}`;
      btn.addEventListener("click", () => {
        state.trimEnabled = true;
        $("trimToggle").checked = true;
        $("trimControls").classList.remove("disabled");
        state.startSec = ch.start_time;
        state.endSec = ch.end_time > ch.start_time ? ch.end_time : dur;
        updateTrimUI();
        if (state.player && state.player.seekTo) {
          state.player.seekTo(state.startSec, true);
        }
        showToast(`'${ch.title}' 구간을 선택했어요`);
      });
      chList.appendChild(btn);
    });
  } else {
    chSec.classList.add("hidden");
  }

  setDownloadMode(state.mode);
  updateTrimUI();
  updateFabVisibility();
}

function renderPlaylistWorkspace(info) {
  state.playlist = info;
  state.video = null;
  $("videoWorkspace").classList.add("hidden");
  $("playlistWorkspace").classList.remove("hidden");

  $("playlistTitle").textContent = info.title;
  $("playlistMeta").textContent = `${info.uploader || "YouTube"} · 총 ${info.count}개 항목`;

  const container = $("playlistItems");
  container.innerHTML = "";
  info.entries.forEach((item) => {
    const row = document.createElement("label");
    row.className = "pl-item";
    row.innerHTML = `
      <input type="checkbox" class="pl-check" data-url="${item.url}" data-title="${escapeHtml(item.title)}" data-thumb="${item.thumbnail || ""}" data-dur="${item.duration || 0}" checked />
      <img src="${item.thumbnail || ""}" alt="" />
      <div class="pl-item-info">
        <div class="pl-item-title">${item.index}. ${escapeHtml(item.title)}</div>
        <div class="pl-item-sub">${escapeHtml(item.uploader || "")} ${item.duration ? "· " + formatSec(item.duration) : ""}</div>
      </div>
    `;
    container.appendChild(row);
  });
}

async function analyzeUrl() {
  const url = $("urlInput").value.trim();
  if (!url) {
    showError("유튜브 링크를 먼저 입력해 주세요.");
    return;
  }
  showError("");
  const btn = $("analyzeBtn");
  btn.disabled = true;
  btn.textContent = "불러오는 중...";
  try {
    const res = await fetch("/api/info", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ url }),
    });
    const data = await res.json();
    if (!res.ok) throw new Error(data.detail || "영상을 불러오지 못했어요.");
    if (data.is_playlist) renderPlaylistWorkspace(data);
    else renderVideoWorkspace(data);
  } catch (err) {
    showError(err.message);
  } finally {
    btn.disabled = false;
    btn.textContent = "불러오기";
  }
}

async function startSingleDownload() {
  if (!state.video) return;
  const payload = {
    url: state.video.webpage_url,
    title: state.video.title,
    thumbnail: state.video.thumbnail,
    duration: state.video.duration,
    mode: state.mode,
    format: state.mode === "audio" ? state.audioFormat : state.videoFormat,
    quality: state.mode === "audio" ? $("audioQualitySelect").value : $("videoQualitySelect").value,
    trim_enabled: state.trimEnabled,
    start_time: state.trimEnabled ? state.startSec : null,
    end_time: state.trimEnabled ? state.endSec : null,
    embed_thumbnail: $("embedThumbCheck").checked,
    embed_metadata: $("embedMetaCheck").checked,
    subtitle_lang: state.mode === "video" ? $("subtitleSelect").value : null,
    audio_fade: $("audioFadeCheck").checked,
    normalize_audio: $("normalizeCheck").checked,
    speed: Number($("speedRange").value) || 1.0,
    custom_filename: $("customFilenameInput").value.trim() || null,
  };

  if (payload.trim_enabled && payload.end_time <= payload.start_time) {
    showError("종료 시간은 시작 시간보다 뒤로 설정해 주세요.");
    return;
  }
  showError("");

  const btn = $("downloadBtn");
  btn.disabled = true;
  try {
    const res = await fetch("/api/download", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload),
    });
    if (!res.ok) {
      const err = await res.json();
      throw new Error(err.detail || "다운로드를 시작하지 못했어요.");
    }
    showToast("다운로드를 시작했어요");
    await refreshTasks(true);
  } catch (err) {
    showError(err.message);
  } finally {
    btn.disabled = false;
  }
}

async function startPlaylistDownload() {
  const checked = [...document.querySelectorAll(".pl-check:checked")];
  if (checked.length === 0) {
    showError("받을 항목을 하나 이상 선택해 주세요.");
    return;
  }
  const preset = $("plModeSelect").value;
  let mode = "audio", format = "mp3", quality = "320";
  if (preset === "audio_m4a") { mode = "audio"; format = "m4a"; quality = "256"; }
  else if (preset === "video_1080") { mode = "video"; format = "mp4"; quality = "1080"; }
  else if (preset === "video_720") { mode = "video"; format = "mp4"; quality = "720"; }

  for (const cb of checked) {
    await fetch("/api/download", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        url: cb.dataset.url,
        title: cb.dataset.title,
        thumbnail: cb.dataset.thumb,
        duration: Number(cb.dataset.dur) || null,
        mode,
        format,
        quality,
        embed_thumbnail: true,
        embed_metadata: true,
      }),
    });
  }
  showToast(`${checked.length}개 항목 다운로드를 시작했어요`);
  await refreshTasks(true);
  pollClipboard();
}

/* ==========================================================
   Video & Audio Editor Studio
   ========================================================== */
function loadEditorMedia(info) {
  const ed = state.editor;
  ed.file = info;
  clearInterval(ed.previewTimer);

  $("editorEmptyCard").classList.add("hidden");
  $("editorWorkspace").classList.remove("hidden");

  $("edFileName").textContent = info.filename;
  const metaParts = [
    info.media_type === "video" ? `영상 ${info.width}×${info.height}` : "음원 파일",
    formatSec(info.duration),
    formatBytes(info.size),
  ];
  $("edFileMeta").textContent = metaParts.join(" · ");

  const box = $("edPlayerBox");
  box.classList.toggle("audio-mode", info.media_type !== "video");
  if (info.media_type === "video") {
    box.innerHTML = `<video id="edMediaEl" controls src="${info.preview_url}"></video>`;
  } else {
    box.innerHTML = `<audio id="edMediaEl" controls src="${info.preview_url}"></audio>`;
  }
  ed.mediaEl = $("edMediaEl");

  // Trim setup
  const dur = Math.max(0.5, info.duration || 1);
  $("edStartRange").max = dur;
  $("edEndRange").max = dur;
  ed.startSec = 0;
  ed.endSec = dur;
  ed.trimEnabled = true;
  $("edTrimToggle").checked = true;
  $("edTrimControls").classList.remove("disabled");
  $("edFilenameInput").value = "";

  // Reset controls
  ed.crop = "original";
  ed.rotate = 0;
  $("edFlipCheck").checked = false;
  $("edMuteCheck").checked = false;
  $("edSpeedRange").value = "1.0";
  $("edSpeedBadge").textContent = "1.0x (원본)";
  $("edVolumeRange").value = "100";
  $("edVolumeBadge").textContent = "100%";
  $("edFadeCheck").checked = false;
  $("edNormCheck").checked = false;
  $("edBassCheck").checked = false;
  $("edCropGroup").querySelectorAll(".tds-chip").forEach((c) => c.classList.toggle("active", c.dataset.val === "original"));
  $("edRotateGroup").querySelectorAll(".tds-chip").forEach((c) => c.classList.toggle("active", c.dataset.val === "0"));

  // Enable/disable video-only output tabs
  const isVideo = info.media_type === "video";
  $("edOutputModeGroup").querySelectorAll(".seg-btn").forEach((btn) => {
    const out = btn.dataset.out;
    btn.disabled = !isVideo && (out === "video" || out === "gif");
  });
  setEditorOutputMode(isVideo ? "video" : "audio");
  updateEditorTrimUI();
}

function setEditorOutputMode(outMode) {
  const ed = state.editor;
  ed.outputMode = outMode;
  $("edOutputModeGroup").querySelectorAll(".seg-btn").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.out === outMode);
  });

  const isGif = outMode === "gif";
  const isVideo = outMode === "video";
  const isAudio = outMode === "audio";

  $("edFormatRow").classList.toggle("hidden", isGif);
  $("edVideoSection").classList.toggle("hidden", isAudio);
  $("edAudioEffectsBox").classList.toggle("hidden", isGif);

  const fmtSel = $("edFormatSelect");
  const qSel = $("edQualitySelect");
  if (isVideo) {
    fmtSel.innerHTML = `
      <option value="mp4">MP4 (표준)</option>
      <option value="mkv">MKV</option>
      <option value="webm">WEBM</option>
    `;
    qSel.innerHTML = `
      <option value="original">원본 해상도 유지</option>
      <option value="1080">1080p (FHD)</option>
      <option value="720">720p (HD · 용량 절약)</option>
      <option value="480">480p (가벼운 용량)</option>
    `;
    $("edSaveBtn").textContent = "편집한 영상 저장하기";
  } else if (isAudio) {
    fmtSel.innerHTML = `
      <option value="mp3">MP3</option>
      <option value="m4a">M4A</option>
      <option value="wav">WAV (무손실)</option>
      <option value="flac">FLAC (무손실)</option>
      <option value="opus">OPUS</option>
    `;
    qSel.innerHTML = `
      <option value="320">320 kbps · 최고 음질</option>
      <option value="256">256 kbps · 고음질</option>
      <option value="192">192 kbps · 표준</option>
      <option value="128">128 kbps · 가벼운 용량</option>
    `;
    $("edSaveBtn").textContent = "편집한 음원 저장하기";
  } else {
    $("edSaveBtn").textContent = "GIF 움짤로 저장하기";
  }
}

function updateEditorTrimUI() {
  const ed = state.editor;
  const dur = ed.file ? ed.file.duration : 0;
  ed.startSec = Math.max(0, Math.min(ed.startSec, dur));
  ed.endSec = Math.max(ed.startSec, Math.min(ed.endSec, dur));

  $("edStartRange").value = ed.startSec;
  $("edEndRange").value = ed.endSec;
  $("edStartInput").value = formatSec(ed.startSec);
  $("edEndInput").value = formatSec(ed.endSec);

  const pctStart = dur > 0 ? (ed.startSec / dur) * 100 : 0;
  const pctEnd = dur > 0 ? (ed.endSec / dur) * 100 : 100;
  $("edRangeFill").style.left = `${pctStart}%`;
  $("edRangeFill").style.width = `${Math.max(0, pctEnd - pctStart)}%`;

  $("edClipBadge").textContent = ed.trimEnabled
    ? `${formatSec(ed.endSec - ed.startSec)} 구간`
    : `전체 ${formatSec(dur)}`;
}

async function pickLocalFileForEditor() {
  try {
    const res = await fetch("/api/editor/pick-file", { method: "POST" });
    const data = await res.json();
    if (!res.ok) throw new Error(data.detail || "파일을 열지 못했어요.");
    if (data.cancelled) return;
    loadEditorMedia(data);
    showToast("편집할 파일을 불러왔어요");
  } catch (err) {
    showToast(err.message);
  }
}

window.openTaskInEditor = async (taskId) => {
  try {
    const res = await fetch(`/api/editor/from-task/${taskId}`, { method: "POST" });
    const data = await res.json();
    if (!res.ok) throw new Error(data.detail || "편집기로 불러오지 못했어요.");
    switchView("editor");
    loadEditorMedia(data);
    window.scrollTo({ top: 0, behavior: "smooth" });
    showToast("편집 스튜디오로 불러왔어요");
  } catch (err) {
    showToast(err.message);
  }
};

async function startEditorProcess() {
  const ed = state.editor;
  if (!ed.file) return;
  if (ed.trimEnabled && ed.endSec <= ed.startSec) {
    showToast("종료 시간은 시작 시간보다 뒤로 설정해 주세요");
    return;
  }

  const payload = {
    file_id: ed.file.file_id,
    output_mode: ed.outputMode,
    format: ed.outputMode === "gif" ? "gif" : $("edFormatSelect").value,
    quality: ed.outputMode === "gif" ? "original" : $("edQualitySelect").value,
    trim_enabled: ed.trimEnabled,
    start_time: ed.trimEnabled ? ed.startSec : null,
    end_time: ed.trimEnabled ? ed.endSec : null,
    speed: Number($("edSpeedRange").value) || 1.0,
    volume: (Number($("edVolumeRange").value) || 100) / 100.0,
    mute: $("edMuteCheck").checked,
    audio_fade: $("edFadeCheck").checked,
    normalize_audio: $("edNormCheck").checked,
    bass_boost: $("edBassCheck").checked,
    aspect_crop: ed.crop,
    rotate: Number(ed.rotate) || 0,
    flip_h: $("edFlipCheck").checked,
    custom_filename: $("edFilenameInput").value.trim() || null,
  };

  const btn = $("edSaveBtn");
  btn.disabled = true;
  try {
    const res = await fetch("/api/editor/process", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload),
    });
    const data = await res.json();
    if (!res.ok) throw new Error(data.detail || "편집을 시작하지 못했어요.");
    showToast("편집을 시작했어요! 아래 목록에서 진행률을 확인하세요");
    await refreshTasks(true);
  } catch (err) {
    showToast(err.message);
  } finally {
    btn.disabled = false;
  }
}

/* ==========================================================
   Download & Edit History List
   ========================================================== */
async function refreshTasks(force = false) {
  try {
    const res = await fetch("/api/tasks");
    const list = await res.json();
    const sig = JSON.stringify(list);
    if (force || sig !== state.lastTasksJson) {
      state.lastTasksJson = sig;
      renderTasks(list);
    }
    const hasActive = list.some(
      (t) => t.status === "queued" || t.status === "downloading" || t.status === "processing"
    );
    clearTimeout(state.pollTimer);
    state.pollTimer = setTimeout(() => refreshTasks(false), hasActive ? 700 : 4000);
  } catch (_) {
    clearTimeout(state.pollTimer);
    state.pollTimer = setTimeout(() => refreshTasks(false), 3000);
  }
}

function renderTasks(list) {
  $("taskCountBadge").textContent = list.length;
  const container = $("taskList");
  if (!list.length) {
    container.innerHTML = '<div class="empty-state">아직 받은 파일이 없어요. 위에서 유튜브 링크를 불러와 시작해 보세요.</div>';
    return;
  }

  container.innerHTML = list
    .map((t) => {
      const isActive = t.status === "queued" || t.status === "downloading" || t.status === "processing";
      const isDone = t.status === "completed";
      const isErr = t.status === "error" || t.status === "cancelled";
      const pct = Math.max(0, Math.min(100, Number(t.percent) || 0));
      const speedTxt = t.download_speed ? `${formatBytes(t.download_speed)}/s` : "";
      const etaTxt = t.eta ? `남은 시간 ${formatSec(t.eta)}` : "";
      const sizeTxt = t.file_size ? formatBytes(t.file_size) : "";
      const speedTag = t.speed && Math.abs(t.speed - 1.0) > 0.01 ? `<span class="tag">${t.speed}x</span>` : "";
      const canEdit = isDone && String(t.format || "").toLowerCase() !== "gif";

      return `
        <div class="task-card">
          <div class="task-top">
            <div class="task-info">
              ${t.thumbnail ? `<img class="task-thumb" src="${t.thumbnail}" alt="" />` : `<div class="task-thumb" style="display:grid;place-items:center;font-size:18px;">${t.mode === "audio" ? "🎵" : "🎬"}</div>`}
              <div style="min-width:0;">
                <div class="task-title" title="${escapeHtml(t.filename || t.title)}">${escapeHtml(t.filename || t.title)}</div>
                <div class="task-tags">
                  <span class="tag ${t.mode}">${t.mode === "audio" ? "음원" : "영상"} ${String(t.format || "").toUpperCase()}</span>
                  ${t.trim_label ? `<span class="tag trim">${t.trim_label}</span>` : ""}
                  ${speedTag}
                  ${sizeTxt ? `<span class="tag">${sizeTxt}</span>` : ""}
                </div>
              </div>
            </div>
            <div class="task-actions">
              ${isDone ? `<button class="tds-btn-weak-blue" onclick="previewFile('${t.id}', '${t.mode}', '${escapeHtml(t.filename || t.title).replaceAll("'", "\\'")}', '${String(t.format || "")}')">재생</button>` : ""}
              ${canEdit ? `<button class="tds-btn-weak-sm" onclick="openTaskInEditor('${t.id}')">편집</button>` : ""}
              ${isDone ? `<button class="tds-btn-weak-sm" onclick="openTaskFolder('${t.id}')">폴더</button>` : ""}
              ${isActive ? `<button class="tds-btn-weak-sm" onclick="cancelTask('${t.id}')">취소</button>` : ""}
              ${!isActive ? `<button class="tds-btn-text" onclick="deleteTask('${t.id}')">삭제</button>` : ""}
            </div>
          </div>
          <div class="progress-bar-bg">
            <div class="progress-bar-fill ${isDone ? "done" : isErr ? "error" : ""}" style="width:${isDone ? 100 : pct}%"></div>
          </div>
          <div class="task-meta-row">
            <span>${escapeHtml(t.stage_label || t.status)}</span>
            <span>${isActive ? `${pct.toFixed(1)}% ${speedTxt} ${etaTxt}` : isDone ? "저장 완료" : ""}</span>
          </div>
          ${t.error ? `<div class="task-error">${escapeHtml(t.error)}</div>` : ""}
        </div>
      `;
    })
    .join("");
}

window.openTaskFolder = async (taskId) => {
  await fetch("/api/open-folder", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ task_id: taskId }),
  });
  showToast("탐색기에서 폴더를 열었어요");
};

window.cancelTask = async (taskId) => {
  await fetch(`/api/tasks/${taskId}/cancel`, { method: "POST" });
  showToast("작업을 취소했어요");
  refreshTasks(true);
};

window.deleteTask = async (taskId) => {
  await fetch(`/api/tasks/${taskId}`, { method: "DELETE" });
  refreshTasks(true);
};

window.previewFile = (taskId, mode, title, fmt) => {
  $("modalTitle").textContent = title;
  const url = `/api/files/${taskId}`;
  if (String(fmt).toLowerCase() === "gif") {
    $("modalBody").innerHTML = `<img src="${url}" style="width:100%;border-radius:14px;display:block;" alt="" />`;
  } else {
    $("modalBody").innerHTML =
      mode === "audio"
        ? `<audio controls autoplay src="${url}"></audio>`
        : `<video controls autoplay src="${url}"></video>`;
  }
  $("previewModal").classList.remove("hidden");
};

function closeModal() {
  $("previewModal").classList.add("hidden");
  $("modalBody").innerHTML = "";
}

function initTheme() {
  const saved = localStorage.getItem("yt_studio_theme") || "light";
  document.documentElement.setAttribute("data-theme", saved);
  $("themeToggleBtn").textContent = saved === "dark" ? "☀️" : "🌙";
  $("themeToggleBtn").addEventListener("click", () => {
    const cur = document.documentElement.getAttribute("data-theme") === "dark" ? "dark" : "light";
    const next = cur === "dark" ? "light" : "dark";
    document.documentElement.setAttribute("data-theme", next);
    localStorage.setItem("yt_studio_theme", next);
    $("themeToggleBtn").textContent = next === "dark" ? "☀️" : "🌙";
  });
}

async function init() {
  initTheme();
  try {
    const res = await fetch("/api/health");
    const h = await res.json();
    $("downloadDirText").textContent = h.download_dir;
    $("statusBadge").textContent = h.ffmpeg ? "준비됨" : "FFmpeg 없음";
  } catch (_) {
    $("statusBadge").textContent = "연결 확인 필요";
  }

  // Main nav
  $("navBrowseBtn").addEventListener("click", () => switchView("browse"));
  $("navDownloadBtn").addEventListener("click", () => switchView("download"));
  $("navEditorBtn").addEventListener("click", () => switchView("editor"));

  // In-app YouTube Search & Watch
  $("openRealYtBtn").addEventListener("click", async () => {
    await fetch("/api/youtube-browser/open", { method: "POST" });
    showToast("생 유튜브 창을 열었어요! 영상에서 우측 하단 버튼을 눌러 바로 받으세요");
  });
  $("ytSearchBtn").addEventListener("click", () => runYouTubeSearch());
  $("ytSearchInput").addEventListener("keydown", (e) => {
    if (e.key === "Enter") runYouTubeSearch();
  });
  document.querySelectorAll(".search-preset").forEach((btn) => {
    btn.addEventListener("click", () => runYouTubeSearch(btn.dataset.q));
  });
  $("bpMp3Btn").addEventListener("click", () => quickDownloadItem(state.browseActive, "audio", "mp3", "320"));
  $("bpMp4Btn").addEventListener("click", () => quickDownloadItem(state.browseActive, "video", "mp4", "1080"));
  $("bpTrimBtn").addEventListener("click", () => {
    if (state.browseActive) openItemForTrim(state.browseActive.url);
  });

  // Floating Action Button (FAB)
  $("fabToggleBtn").addEventListener("click", () => {
    $("fabMenu").classList.toggle("hidden");
  });
  $("fabMp3Btn").addEventListener("click", () => {
    $("fabMenu").classList.add("hidden");
    quickDownloadItem(getActiveQuickVideo(), "audio", "mp3", "320");
  });
  $("fabMp4Btn").addEventListener("click", () => {
    $("fabMenu").classList.add("hidden");
    quickDownloadItem(getActiveQuickVideo(), "video", "mp4", "1080");
  });
  $("fabTrimBtn").addEventListener("click", () => {
    const active = getActiveQuickVideo();
    if (active) openItemForTrim(active.url);
  });

  // Clipboard Auto-Detect Toggle & Mini Popup
  $("clipWatchToggleBtn").addEventListener("click", async () => {
    const next = !state.clipEnabled;
    const res = await fetch("/api/clipboard/toggle", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ enabled: next }),
    });
    const d = await res.json();
    state.clipEnabled = Boolean(d.enabled);
    updateClipToggleUI();
    showToast(state.clipEnabled ? "유튜브 링크 자동 감지를 켰어요" : "링크 자동 감지를 껐어요");
  });
  $("clipCloseBtn").addEventListener("click", dismissClipPopup);
  $("clipMp3Btn").addEventListener("click", () => {
    if (state.clipCurrent) quickDownloadItem(state.clipCurrent, "audio", "mp3", "320");
    dismissClipPopup();
  });
  $("clipMp4Btn").addEventListener("click", () => {
    if (state.clipCurrent) quickDownloadItem(state.clipCurrent, "video", "mp4", "1080");
    dismissClipPopup();
  });
  $("clipOpenBtn").addEventListener("click", () => {
    if (state.clipCurrent) openItemForTrim(state.clipCurrent.url);
    dismissClipPopup();
  });

  // Quick audio/video cards & workspace tabs
  document.querySelectorAll(".quick-mode-card").forEach((card) => {
    card.addEventListener("click", () => setDownloadMode(card.dataset.mode));
  });
  document.querySelectorAll("#videoWorkspace .seg-btn").forEach((tab) => {
    tab.addEventListener("click", () => setDownloadMode(tab.dataset.mode));
  });

  // URL & folder controls
  $("analyzeBtn").addEventListener("click", analyzeUrl);
  $("urlInput").addEventListener("keydown", (e) => {
    if (e.key === "Enter") analyzeUrl();
  });

  $("pasteBtn").addEventListener("click", async () => {
    try {
      const txt = await navigator.clipboard.readText();
      if (txt) {
        $("urlInput").value = txt;
        showToast("링크를 붙여넣었어요");
        analyzeUrl();
      }
    } catch (_) {
      $("urlInput").focus();
    }
  });

  $("pickFolderBtn").addEventListener("click", async () => {
    const res = await fetch("/api/pick-folder", { method: "POST" });
    const data = await res.json();
    if (data.download_dir) {
      $("downloadDirText").textContent = data.download_dir;
      if (data.changed) showToast("저장 폴더를 변경했어요");
    }
  });

  $("openDirBtn").addEventListener("click", async () => {
    await fetch("/api/open-folder", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({}),
    });
    showToast("저장 폴더를 열었어요");
  });

  // Download format chips
  $("audioFormatGroup").addEventListener("click", (e) => {
    const btn = e.target.closest(".tds-chip");
    if (!btn) return;
    $("audioFormatGroup").querySelectorAll(".tds-chip").forEach((p) => p.classList.remove("active"));
    btn.classList.add("active");
    state.audioFormat = btn.dataset.val;
    updateDownloadButtonText();
  });

  $("videoFormatGroup").addEventListener("click", (e) => {
    const btn = e.target.closest(".tds-chip");
    if (!btn) return;
    $("videoFormatGroup").querySelectorAll(".tds-chip").forEach((p) => p.classList.remove("active"));
    btn.classList.add("active");
    state.videoFormat = btn.dataset.val;
    updateDownloadButtonText();
  });

  // Download trim controls
  $("trimToggle").addEventListener("change", (e) => {
    state.trimEnabled = e.target.checked;
    $("trimControls").classList.toggle("disabled", !state.trimEnabled);
    updateTrimUI();
  });
  $("startRange").addEventListener("input", (e) => {
    state.startSec = Math.min(Number(e.target.value), state.endSec - 1);
    updateTrimUI();
  });
  $("endRange").addEventListener("input", (e) => {
    state.endSec = Math.max(Number(e.target.value), state.startSec + 1);
    updateTrimUI();
  });
  $("startTimeInput").addEventListener("change", (e) => {
    const sec = parseTimeStr(e.target.value);
    if (sec !== null) { state.startSec = Math.min(sec, state.endSec - 0.5); updateTrimUI(); }
  });
  $("endTimeInput").addEventListener("change", (e) => {
    const sec = parseTimeStr(e.target.value);
    if (sec !== null) { state.endSec = Math.max(sec, state.startSec + 0.5); updateTrimUI(); }
  });
  $("setStartNowBtn").addEventListener("click", () => {
    if (state.player && typeof state.player.getCurrentTime === "function") {
      state.startSec = Math.floor(state.player.getCurrentTime());
      if (state.endSec <= state.startSec) state.endSec = state.video.duration;
      updateTrimUI();
      showToast(`시작 시간을 ${formatSec(state.startSec)}로 맞췄어요`);
    }
  });
  $("setEndNowBtn").addEventListener("click", () => {
    if (state.player && typeof state.player.getCurrentTime === "function") {
      state.endSec = Math.ceil(state.player.getCurrentTime());
      if (state.endSec <= state.startSec) state.startSec = 0;
      updateTrimUI();
      showToast(`종료 시간을 ${formatSec(state.endSec)}로 맞췄어요`);
    }
  });
  $("previewTrimBtn").addEventListener("click", () => {
    if (!state.player || typeof state.player.seekTo !== "function") return;
    clearInterval(state.previewTimer);
    state.player.seekTo(state.startSec, true);
    state.player.playVideo();
    state.previewTimer = setInterval(() => {
      if (!state.player || typeof state.player.getCurrentTime !== "function") {
        clearInterval(state.previewTimer);
        return;
      }
      if (state.player.getCurrentTime() >= state.endSec) {
        state.player.pauseVideo();
        clearInterval(state.previewTimer);
      }
    }, 250);
  });
  $("resetTrimBtn").addEventListener("click", () => {
    if (!state.video) return;
    state.startSec = 0;
    state.endSec = state.video.duration;
    updateTrimUI();
  });

  // Download speed
  const updateSpeedLabel = () => {
    const v = Number($("speedRange").value);
    $("speedValueBadge").textContent = Math.abs(v - 1.0) < 0.01 ? "1.0x (원본)" : `${v.toFixed(2).replace(/0$/, "")}x`;
  };
  $("speedRange").addEventListener("input", updateSpeedLabel);
  document.querySelectorAll(".speed-preset").forEach((btn) => {
    btn.addEventListener("click", () => {
      $("speedRange").value = btn.dataset.speed;
      updateSpeedLabel();
    });
  });

  $("downloadBtn").addEventListener("click", startSingleDownload);
  $("plDownloadBtn").addEventListener("click", startPlaylistDownload);
  $("plToggleAllBtn").addEventListener("click", () => {
    const checks = [...document.querySelectorAll(".pl-check")];
    const allChecked = checks.every((c) => c.checked);
    checks.forEach((c) => (c.checked = !allChecked));
  });

  /* ---------- Editor Event Listeners ---------- */
  $("edPickFileBtn").addEventListener("click", pickLocalFileForEditor);
  $("edChangeFileBtn").addEventListener("click", pickLocalFileForEditor);

  $("edOutputModeGroup").addEventListener("click", (e) => {
    const btn = e.target.closest(".seg-btn");
    if (!btn || btn.disabled) return;
    setEditorOutputMode(btn.dataset.out);
  });

  $("edTrimToggle").addEventListener("change", (e) => {
    state.editor.trimEnabled = e.target.checked;
    $("edTrimControls").classList.toggle("disabled", !state.editor.trimEnabled);
    updateEditorTrimUI();
  });
  $("edStartRange").addEventListener("input", (e) => {
    state.editor.startSec = Math.min(Number(e.target.value), state.editor.endSec - 0.5);
    updateEditorTrimUI();
  });
  $("edEndRange").addEventListener("input", (e) => {
    state.editor.endSec = Math.max(Number(e.target.value), state.editor.startSec + 0.5);
    updateEditorTrimUI();
  });
  $("edStartInput").addEventListener("change", (e) => {
    const sec = parseTimeStr(e.target.value);
    if (sec !== null) { state.editor.startSec = Math.min(sec, state.editor.endSec - 0.2); updateEditorTrimUI(); }
  });
  $("edEndInput").addEventListener("change", (e) => {
    const sec = parseTimeStr(e.target.value);
    if (sec !== null) { state.editor.endSec = Math.max(sec, state.editor.startSec + 0.2); updateEditorTrimUI(); }
  });
  $("edSetStartNowBtn").addEventListener("click", () => {
    const el = state.editor.mediaEl;
    if (!el) return;
    state.editor.startSec = Math.floor(el.currentTime * 10) / 10;
    if (state.editor.endSec <= state.editor.startSec) state.editor.endSec = state.editor.file.duration;
    updateEditorTrimUI();
    showToast(`시작 시간을 ${formatSec(state.editor.startSec)}로 맞췄어요`);
  });
  $("edSetEndNowBtn").addEventListener("click", () => {
    const el = state.editor.mediaEl;
    if (!el) return;
    state.editor.endSec = Math.ceil(el.currentTime * 10) / 10;
    if (state.editor.endSec <= state.editor.startSec) state.editor.startSec = 0;
    updateEditorTrimUI();
    showToast(`종료 시간을 ${formatSec(state.editor.endSec)}로 맞췄어요`);
  });
  $("edPreviewTrimBtn").addEventListener("click", () => {
    const el = state.editor.mediaEl;
    if (!el) return;
    clearInterval(state.editor.previewTimer);
    el.currentTime = state.editor.startSec;
    el.play();
    state.editor.previewTimer = setInterval(() => {
      if (el.currentTime >= state.editor.endSec) {
        el.pause();
        clearInterval(state.editor.previewTimer);
      }
    }, 150);
  });
  $("edResetTrimBtn").addEventListener("click", () => {
    if (!state.editor.file) return;
    state.editor.startSec = 0;
    state.editor.endSec = state.editor.file.duration;
    updateEditorTrimUI();
  });

  $("edCropGroup").addEventListener("click", (e) => {
    const btn = e.target.closest(".tds-chip");
    if (!btn) return;
    $("edCropGroup").querySelectorAll(".tds-chip").forEach((c) => c.classList.remove("active"));
    btn.classList.add("active");
    state.editor.crop = btn.dataset.val;
  });
  $("edRotateGroup").addEventListener("click", (e) => {
    const btn = e.target.closest(".tds-chip");
    if (!btn) return;
    $("edRotateGroup").querySelectorAll(".tds-chip").forEach((c) => c.classList.remove("active"));
    btn.classList.add("active");
    state.editor.rotate = Number(btn.dataset.val) || 0;
  });

  const updateEdSpeed = () => {
    const v = Number($("edSpeedRange").value);
    $("edSpeedBadge").textContent = Math.abs(v - 1.0) < 0.01 ? "1.0x (원본)" : `${v.toFixed(2).replace(/0$/, "")}x`;
  };
  $("edSpeedRange").addEventListener("input", updateEdSpeed);
  document.querySelectorAll(".ed-speed-preset").forEach((btn) => {
    btn.addEventListener("click", () => {
      $("edSpeedRange").value = btn.dataset.speed;
      updateEdSpeed();
    });
  });

  $("edVolumeRange").addEventListener("input", (e) => {
    $("edVolumeBadge").textContent = `${e.target.value}%`;
  });

  $("edSaveBtn").addEventListener("click", startEditorProcess);

  $("closeModalBtn").addEventListener("click", closeModal);
  $("modalBackdrop").addEventListener("click", closeModal);

  await refreshTasks(true);
  pollClipboard();
}

init();
