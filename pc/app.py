import asyncio
import ctypes
import json
import os
import re
import shutil
import socket
import subprocess
import sys
import threading
import time
import uuid
import webbrowser
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Any, Dict, List, Optional

if sys.stdout is None:
    sys.stdout = open(os.devnull, "w", encoding="utf-8")
if sys.stderr is None:
    sys.stderr = open(os.devnull, "w", encoding="utf-8")

from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, HTMLResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel
import yt_dlp
from yt_dlp.utils import download_range_func

IS_FROZEN = getattr(sys, "frozen", False)
BASE_DIR = Path(sys.executable).resolve().parent if IS_FROZEN else Path(__file__).resolve().parent
RESOURCE_DIR = Path(getattr(sys, "_MEIPASS", BASE_DIR))
STATIC_DIR = RESOURCE_DIR / "static"
if not STATIC_DIR.exists():
    STATIC_DIR = BASE_DIR / "static"

DATA_DIR = (
    Path(os.environ.get("APPDATA", str(Path.home()))) / "YT Studio"
    if IS_FROZEN
    else BASE_DIR
)
DEFAULT_DOWNLOAD_DIR = (
    Path.home() / "Downloads" / "YT Studio"
    if IS_FROZEN
    else BASE_DIR / "downloads"
)
HISTORY_FILE = DATA_DIR / "history.json"
SETTINGS_FILE = DATA_DIR / "settings.json"

DATA_DIR.mkdir(parents=True, exist_ok=True)
DEFAULT_DOWNLOAD_DIR.mkdir(parents=True, exist_ok=True)
STATIC_DIR.mkdir(parents=True, exist_ok=True)

# Prepend bundled FFmpeg directory to PATH if present
FFMPEG_DIR: Optional[Path] = None
for _candidate in (BASE_DIR / "bin", RESOURCE_DIR / "bin"):
    if (_candidate / "ffmpeg.exe").is_file():
        FFMPEG_DIR = _candidate
        os.environ["PATH"] = str(_candidate) + os.pathsep + os.environ.get("PATH", "")
        break


@asynccontextmanager
async def lifespan(_app: FastAPI):
    load_history()
    start_clipboard_watcher()
    yield


app = FastAPI(title="YT Studio Downloader", lifespan=lifespan)
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)
app.mount("/static", StaticFiles(directory=str(STATIC_DIR)), name="static")

_server_port: int = 8785
_main_window: Any = None
_yt_window: Any = None

tasks_lock = threading.Lock()
tasks: Dict[str, Dict[str, Any]] = {}
cancel_flags: Dict[str, bool] = {}
editor_files: Dict[str, str] = {}

NO_WINDOW = getattr(subprocess, "CREATE_NO_WINDOW", 0)

YT_URL_RE = re.compile(
    r"https?://(?:(?:www|m|music)\.)?(?:youtube\.com/(?:watch\?[^\s\"<>]+|shorts/[A-Za-z0-9_-]+[^\s\"<>]*|live/[A-Za-z0-9_-]+[^\s\"<>]*)|youtu\.be/[A-Za-z0-9_-]+[^\s\"<>]*)",
    re.IGNORECASE,
)

clipboard_lock = threading.Lock()
clipboard_state: Dict[str, Any] = {
    "seq": 0,
    "url": None,
    "title": None,
    "thumbnail": None,
    "duration": 0,
    "uploader": None,
    "dismissed_seq": 0,
    "enabled": True,
}
_watcher_started = False
_active_popup_lock = threading.Lock()


def read_windows_clipboard_text() -> Optional[str]:
    if os.name != "nt":
        return None
    CF_UNICODETEXT = 13
    user32 = ctypes.windll.user32
    kernel32 = ctypes.windll.kernel32
    kernel32.GlobalLock.restype = ctypes.c_void_p
    kernel32.GlobalLock.argtypes = [ctypes.c_void_p]
    kernel32.GlobalUnlock.argtypes = [ctypes.c_void_p]
    user32.GetClipboardData.restype = ctypes.c_void_p

    if not user32.OpenClipboard(0):
        return None
    try:
        handle = user32.GetClipboardData(CF_UNICODETEXT)
        if not handle:
            return None
        ptr = kernel32.GlobalLock(handle)
        if not ptr:
            return None
        try:
            return ctypes.wstring_at(ptr)
        finally:
            kernel32.GlobalUnlock(handle)
    except Exception:
        return None
    finally:
        user32.CloseClipboard()


def extract_youtube_url(text: Optional[str]) -> Optional[str]:
    if not text:
        return None
    m = YT_URL_RE.search(text)
    if not m:
        return None
    return m.group(0).rstrip(".,)]>\"'")


def show_windows_corner_popup(url: str, title: Optional[str] = None) -> None:
    """Shows a small, unobtrusive Toss-style floating popup at bottom-right of the screen."""
    if os.name != "nt":
        return

    def _run() -> None:
        if not _active_popup_lock.acquire(blocking=False):
            return
        try:
            import tkinter as tk

            root = tk.Tk()
            root.overrideredirect(True)
            root.attributes("-topmost", True)
            root.configure(bg="#ffffff")

            w, h = 340, 132
            sw = root.winfo_screenwidth()
            sh = root.winfo_screenheight()
            x = sw - w - 20
            y = sh - h - 64
            root.geometry(f"{w}x{h}+{x}+{y}")

            # Outer subtle border frame
            outer = tk.Frame(root, bg="#d1d6db", padx=1, pady=1)
            outer.pack(fill="both", expand=True)
            card = tk.Frame(outer, bg="#ffffff", padx=16, pady=12)
            card.pack(fill="both", expand=True)

            top = tk.Frame(card, bg="#ffffff")
            top.pack(fill="x")
            tk.Label(
                top,
                text="▶ YT Studio · 복사한 유튜브를 받을까요?",
                bg="#ffffff",
                fg="#3182f6",
                font=("Malgun Gothic", 9, "bold"),
            ).pack(side="left")

            def close_popup() -> None:
                try:
                    root.destroy()
                except Exception:
                    pass

            tk.Button(
                top,
                text="✕",
                command=close_popup,
                bg="#ffffff",
                fg="#8b95a1",
                activebackground="#f2f4f6",
                bd=0,
                font=("Malgun Gothic", 9, "bold"),
                cursor="hand2",
            ).pack(side="right")

            display_title = (title or url).strip()
            if len(display_title) > 40:
                display_title = display_title[:39] + "…"
            tk.Label(
                card,
                text=display_title,
                bg="#ffffff",
                fg="#191f28",
                font=("Malgun Gothic", 10, "bold"),
                anchor="w",
            ).pack(fill="x", pady=(6, 10))

            btns = tk.Frame(card, bg="#ffffff")
            btns.pack(fill="x")

            def quick_dl(mode: str, fmt: str, qual: str) -> None:
                start_download(
                    DownloadRequest(
                        url=url,
                        title=title,
                        mode=mode,
                        format=fmt,
                        quality=qual,
                        embed_thumbnail=True,
                        embed_metadata=True,
                    )
                )
                close_popup()

            tk.Button(
                btns,
                text="🎵 MP3 바로 받기",
                command=lambda: quick_dl("audio", "mp3", "320"),
                bg="#3182f6",
                fg="#ffffff",
                activebackground="#2272eb",
                activeforeground="#ffffff",
                bd=0,
                padx=12,
                pady=6,
                font=("Malgun Gothic", 9, "bold"),
                cursor="hand2",
            ).pack(side="left", padx=(0, 6))

            tk.Button(
                btns,
                text="🎬 MP4 받기",
                command=lambda: quick_dl("video", "mp4", "1080"),
                bg="#e8f3ff",
                fg="#3182f6",
                activebackground="#d0e5ff",
                activeforeground="#3182f6",
                bd=0,
                padx=12,
                pady=6,
                font=("Malgun Gothic", 9, "bold"),
                cursor="hand2",
            ).pack(side="left")

            # Auto-dismiss after 12 seconds
            root.after(12000, close_popup)
            root.mainloop()
        except Exception:
            pass
        finally:
            _active_popup_lock.release()

    threading.Thread(target=_run, daemon=True).start()


def _is_main_window_foreground() -> bool:
    if os.name != "nt":
        return True
    try:
        user32 = ctypes.windll.user32
        hwnd = user32.GetForegroundWindow()
        if not hwnd:
            return False
        length = user32.GetWindowTextLengthW(hwnd)
        buf = ctypes.create_unicode_buffer(length + 1)
        user32.GetWindowTextW(hwnd, buf, length + 1)
        return "YT Studio" in buf.value
    except Exception:
        return False


def start_clipboard_watcher() -> None:
    global _watcher_started
    if _watcher_started:
        return
    _watcher_started = True

    saved = load_settings()
    with clipboard_lock:
        clipboard_state["enabled"] = bool(saved.get("clipboard_watch", True))

    def _loop() -> None:
        last_seen = extract_youtube_url(read_windows_clipboard_text())
        while True:
            time.sleep(0.7)
            with clipboard_lock:
                enabled = clipboard_state["enabled"]
            if not enabled:
                continue
            cur = extract_youtube_url(read_windows_clipboard_text())
            if cur and cur != last_seen:
                last_seen = cur
                with clipboard_lock:
                    clipboard_state["seq"] += 1
                    seq = clipboard_state["seq"]
                    clipboard_state["url"] = cur
                    clipboard_state["title"] = None
                    clipboard_state["thumbnail"] = None
                    clipboard_state["duration"] = 0
                    clipboard_state["uploader"] = None

                # Fetch quick metadata in background
                def _enrich(target_url: str, target_seq: int) -> None:
                    title: Optional[str] = None
                    thumb: Optional[str] = None
                    dur = 0.0
                    uploader: Optional[str] = None
                    try:
                        with yt_dlp.YoutubeDL(
                            {"quiet": True, "no_warnings": True, "skip_download": True, "noplaylist": True}
                        ) as ydl:
                            info = ydl.extract_info(target_url, download=False)
                            if info:
                                title = info.get("title")
                                thumb = info.get("thumbnail")
                                dur = float(info.get("duration") or 0)
                                uploader = info.get("uploader") or info.get("channel")
                    except Exception:
                        pass
                    with clipboard_lock:
                        if clipboard_state["seq"] == target_seq:
                            clipboard_state["title"] = title
                            clipboard_state["thumbnail"] = thumb
                            clipboard_state["duration"] = dur
                            clipboard_state["uploader"] = uploader
                    # If user is in Chrome/another app, show native bottom-right mini popup!
                    if not _is_main_window_foreground():
                        show_windows_corner_popup(target_url, title)

                threading.Thread(target=_enrich, args=(cur, seq), daemon=True).start()

    threading.Thread(target=_loop, daemon=True).start()


class DownloadCancelled(Exception):
    pass


def load_settings() -> Dict[str, Any]:
    if SETTINGS_FILE.exists():
        try:
            data = json.loads(SETTINGS_FILE.read_text(encoding="utf-8"))
            if data.get("download_dir"):
                return data
        except Exception:
            pass
    return {"download_dir": str(DEFAULT_DOWNLOAD_DIR)}


def save_settings(data: Dict[str, Any]) -> None:
    SETTINGS_FILE.write_text(
        json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8"
    )


def load_history() -> None:
    if not HISTORY_FILE.exists():
        return
    try:
        items = json.loads(HISTORY_FILE.read_text(encoding="utf-8"))
        with tasks_lock:
            for item in items:
                if item.get("status") in ("queued", "downloading", "processing"):
                    item["status"] = "error"
                    item["error"] = "이전 실행이 중단되었습니다."
                tasks[item["id"]] = item
    except Exception:
        pass


def save_history() -> None:
    with tasks_lock:
        ordered = sorted(
            tasks.values(), key=lambda x: x.get("created_at", 0), reverse=True
        )[:100]
    try:
        HISTORY_FILE.write_text(
            json.dumps(ordered, ensure_ascii=False, indent=2), encoding="utf-8"
        )
    except Exception:
        pass


def sanitize_filename(name: str) -> str:
    cleaned = re.sub(r'[<>:"/\\|?*\x00-\x1f]', "_", name).strip().strip(".")
    return cleaned[:150] or "youtube_download"


def format_time_tag(seconds: float) -> str:
    total = int(max(0, round(seconds)))
    h, rem = divmod(total, 3600)
    m, s = divmod(rem, 60)
    if h > 0:
        return f"{h:02d}-{m:02d}-{s:02d}"
    return f"{m:02d}-{s:02d}"


def build_atempo_filter(speed: float) -> str:
    filters: List[str] = []
    remaining = speed
    while remaining > 2.0:
        filters.append("atempo=2.0")
        remaining /= 2.0
    while remaining < 0.5:
        filters.append("atempo=0.5")
        remaining /= 0.5
    filters.append(f"atempo={remaining:.4f}")
    return ",".join(filters)


class InfoRequest(BaseModel):
    url: str


class DownloadRequest(BaseModel):
    url: str
    title: Optional[str] = None
    thumbnail: Optional[str] = None
    duration: Optional[float] = None
    mode: str = "audio"  # "audio" | "video"
    format: str = "mp3"  # mp3, m4a, wav, flac, opus | mp4, mkv, webm
    quality: str = "320"  # audio bitrate or video height ("best", "1080", etc.)
    trim_enabled: bool = False
    start_time: Optional[float] = None
    end_time: Optional[float] = None
    embed_thumbnail: bool = True
    embed_metadata: bool = True
    subtitle_lang: Optional[str] = None
    audio_fade: bool = False
    normalize_audio: bool = False
    speed: float = 1.0
    custom_filename: Optional[str] = None
    output_dir: Optional[str] = None


class OpenFolderRequest(BaseModel):
    path: Optional[str] = None
    task_id: Optional[str] = None


class SettingsRequest(BaseModel):
    download_dir: str


@app.get("/", response_class=HTMLResponse)
def index() -> HTMLResponse:
    html_path = STATIC_DIR / "index.html"
    return HTMLResponse(html_path.read_text(encoding="utf-8"))


@app.get("/api/health")
def health() -> Dict[str, Any]:
    return {
        "ok": True,
        "ffmpeg": shutil.which("ffmpeg") is not None,
        "yt_dlp": yt_dlp.version.__version__,
        "download_dir": load_settings()["download_dir"],
    }


@app.get("/api/settings")
def get_settings() -> Dict[str, Any]:
    return load_settings()


@app.post("/api/settings")
def update_settings(req: SettingsRequest) -> Dict[str, Any]:
    target = Path(req.download_dir).expanduser()
    try:
        target.mkdir(parents=True, exist_ok=True)
    except Exception as exc:
        raise HTTPException(status_code=400, detail=f"폴더를 만들 수 없습니다: {exc}")
    data = {"download_dir": str(target.resolve())}
    save_settings(data)
    return data


@app.post("/api/pick-folder")
def pick_folder() -> Dict[str, Any]:
    current = load_settings()["download_dir"]
    try:
        import tkinter as tk
        from tkinter import filedialog

        root = tk.Tk()
        root.withdraw()
        root.attributes("-topmost", True)
        root.update()
        chosen = filedialog.askdirectory(
            initialdir=current if os.path.isdir(current) else str(DEFAULT_DOWNLOAD_DIR),
            title="다운로드 저장 폴더 선택",
            parent=root,
        )
        root.destroy()
        if chosen:
            chosen_norm = os.path.normpath(chosen)
            Path(chosen_norm).mkdir(parents=True, exist_ok=True)
            save_settings({"download_dir": chosen_norm})
            return {"download_dir": chosen_norm, "changed": True}
        return {"download_dir": current, "changed": False}
    except Exception as exc:
        raise HTTPException(status_code=500, detail=str(exc))


@app.post("/api/info")
def fetch_info(req: InfoRequest) -> Dict[str, Any]:
    url = req.url.strip()
    if not url:
        raise HTTPException(status_code=400, detail="유튜브 URL을 입력해주세요.")

    ydl_opts = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "extract_flat": "in_playlist",
    }

    try:
        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            info = ydl.extract_info(url, download=False)
    except Exception as exc:
        raise HTTPException(status_code=400, detail=f"영상 정보를 불러올 수 없습니다: {exc}")

    if not info:
        raise HTTPException(status_code=404, detail="영상 정보를 찾을 수 없습니다.")

    if info.get("_type") == "playlist" and info.get("entries"):
        entries = []
        for idx, entry in enumerate(info.get("entries") or []):
            if not entry:
                continue
            vid = entry.get("id")
            entry_url = entry.get("url") or (
                f"https://www.youtube.com/watch?v={vid}" if vid else ""
            )
            if entry_url and not entry_url.startswith("http"):
                entry_url = f"https://www.youtube.com/watch?v={entry_url}"
            thumbs = entry.get("thumbnails") or []
            thumb = entry.get("thumbnail") or (thumbs[-1]["url"] if thumbs else "")
            entries.append(
                {
                    "index": idx + 1,
                    "id": vid,
                    "title": entry.get("title") or f"영상 {idx + 1}",
                    "duration": entry.get("duration") or 0,
                    "uploader": entry.get("uploader") or entry.get("channel") or "",
                    "thumbnail": thumb,
                    "url": entry_url,
                }
            )
        return {
            "is_playlist": True,
            "id": info.get("id"),
            "title": info.get("title") or "재생목록",
            "uploader": info.get("uploader") or info.get("channel") or "",
            "count": len(entries),
            "entries": entries,
        }

    formats = info.get("formats") or []
    heights = sorted(
        {
            int(f["height"])
            for f in formats
            if f.get("vcodec") not in (None, "none") and f.get("height")
        },
        reverse=True,
    )
    if not heights:
        heights = [1080, 720, 480, 360]

    sub_langs: List[Dict[str, str]] = []
    seen_langs = set()
    for lang_code in (info.get("subtitles") or {}).keys():
        if lang_code not in seen_langs:
            seen_langs.add(lang_code)
            sub_langs.append({"code": lang_code, "label": f"{lang_code} (직접 자막)"})
    for lang_code in ("ko", "en", "ja"):
        if lang_code in (info.get("automatic_captions") or {}) and lang_code not in seen_langs:
            seen_langs.add(lang_code)
            sub_langs.append({"code": lang_code, "label": f"{lang_code} (자동 생성)"})

    chapters = []
    for ch in info.get("chapters") or []:
        chapters.append(
            {
                "title": ch.get("title") or "구간",
                "start_time": float(ch.get("start_time") or 0),
                "end_time": float(ch.get("end_time") or 0),
            }
        )

    return {
        "is_playlist": False,
        "id": info.get("id"),
        "title": info.get("title") or "제목 없음",
        "uploader": info.get("uploader") or info.get("channel") or "",
        "duration": float(info.get("duration") or 0),
        "thumbnail": info.get("thumbnail") or "",
        "view_count": info.get("view_count"),
        "upload_date": info.get("upload_date"),
        "webpage_url": info.get("webpage_url") or url,
        "video_qualities": heights,
        "subtitles": sub_langs,
        "chapters": chapters,
    }


def apply_ffmpeg_effects(
    input_path: Path,
    mode: str,
    fmt: str,
    quality: str,
    audio_fade: bool,
    normalize_audio: bool,
    speed: float,
    clip_duration: Optional[float],
) -> Path:
    needs_speed = abs(speed - 1.0) > 0.01
    if not (audio_fade or normalize_audio or needs_speed):
        return input_path

    temp_out = input_path.with_name(f"{input_path.stem}_fx{input_path.suffix}")
    af_parts: List[str] = []
    vf_parts: List[str] = []

    if needs_speed:
        af_parts.append(build_atempo_filter(speed))
        if mode == "video":
            vf_parts.append(f"setpts={1.0 / speed:.5f}*PTS")

    if normalize_audio:
        af_parts.append("loudnorm=I=-14:TP=-1.5:LRA=11")

    if audio_fade:
        fade_len = 1.2
        af_parts.append(f"afade=t=in:st=0:d={fade_len}")
        if clip_duration and clip_duration > fade_len * 2.2:
            adj_dur = clip_duration / speed if needs_speed else clip_duration
            fade_start = max(0.0, adj_dur - fade_len)
            af_parts.append(f"afade=t=out:st={fade_start:.2f}:d={fade_len}")

    cmd = ["ffmpeg", "-y", "-i", str(input_path)]
    if vf_parts:
        cmd += ["-vf", ",".join(vf_parts)]
    if af_parts:
        cmd += ["-af", ",".join(af_parts)]

    if mode == "audio":
        if fmt == "mp3":
            cmd += ["-c:a", "libmp3lame", "-b:a", f"{quality}k"]
        elif fmt == "m4a":
            cmd += ["-c:a", "aac", "-b:a", f"{quality}k"]
        elif fmt == "opus":
            cmd += ["-c:a", "libopus", "-b:a", f"{quality}k"]
        elif fmt == "flac":
            cmd += ["-c:a", "flac"]
        elif fmt == "wav":
            cmd += ["-c:a", "pcm_s16le"]
    else:
        if vf_parts:
            cmd += ["-c:v", "libx264", "-preset", "fast", "-crf", "20"]
        else:
            cmd += ["-c:v", "copy"]
        cmd += ["-c:a", "aac", "-b:a", "192k"]

    cmd.append(str(temp_out))
    proc = subprocess.run(cmd, capture_output=True, text=True, creationflags=NO_WINDOW)
    if proc.returncode != 0 or not temp_out.exists():
        if temp_out.exists():
            temp_out.unlink(missing_ok=True)
        raise RuntimeError(f"FFmpeg 후처리 실패: {proc.stderr[-300:]}")

    shutil.move(str(temp_out), str(input_path))
    return input_path


def run_download_job(task_id: str, req: DownloadRequest) -> None:
    def update_task(**kwargs: Any) -> None:
        with tasks_lock:
            if task_id in tasks:
                tasks[task_id].update(kwargs)

    out_dir = Path(req.output_dir or load_settings()["download_dir"]).expanduser()
    out_dir.mkdir(parents=True, exist_ok=True)

    trim_active = (
        req.trim_enabled
        and req.start_time is not None
        and req.end_time is not None
        and req.end_time > req.start_time
    )
    clip_duration = (
        (req.end_time - req.start_time) if trim_active else req.duration
    )

    if req.custom_filename and req.custom_filename.strip():
        base_name = sanitize_filename(req.custom_filename.strip())
    elif req.title:
        base_name = sanitize_filename(req.title)
    else:
        base_name = "%(title).120s"

    if trim_active and req.start_time is not None and req.end_time is not None:
        tag = f" [{format_time_tag(req.start_time)}~{format_time_tag(req.end_time)}]"
        if not base_name.endswith(tag):
            base_name = f"{base_name}{tag}"

    # Ensure unique filename if custom/known base_name already exists
    if "%(" not in base_name:
        candidate = out_dir / f"{base_name}.{req.format}"
        counter = 1
        while candidate.exists():
            candidate = out_dir / f"{base_name} ({counter}).{req.format}"
            counter += 1
        outtmpl = str(candidate.with_suffix(".%(ext)s"))
    else:
        outtmpl = str(out_dir / f"{base_name}.%(ext)s")

    final_filepath: List[str] = []

    def progress_hook(d: Dict[str, Any]) -> None:
        if cancel_flags.get(task_id):
            raise DownloadCancelled("사용자가 다운로드를 취소했습니다.")
        status = d.get("status")
        if status == "downloading":
            total = d.get("total_bytes") or d.get("total_bytes_estimate") or 0
            downloaded = d.get("downloaded_bytes") or 0
            pct = (downloaded / total * 100.0) if total else 0.0
            update_task(
                status="downloading",
                percent=round(min(pct, 99.5), 1),
                download_speed=d.get("speed") or 0,
                eta=d.get("eta"),
                downloaded_bytes=downloaded,
                total_bytes=total,
                stage_label="구간 다운로드 중..." if trim_active else "다운로드 중...",
            )
        elif status == "finished":
            if d.get("filename"):
                final_filepath.append(d["filename"])
            update_task(
                status="processing",
                percent=99.0,
                stage_label="변환 및 병합 중...",
            )

    def postprocessor_hook(d: Dict[str, Any]) -> None:
        if cancel_flags.get(task_id):
            raise DownloadCancelled("사용자가 다운로드를 취소했습니다.")
        if d.get("status") == "finished":
            fp = d.get("info_dict", {}).get("filepath")
            if fp:
                final_filepath.append(fp)

    postprocessors: List[Dict[str, Any]] = []
    ydl_opts: Dict[str, Any] = {
        "outtmpl": outtmpl,
        "noplaylist": True,
        "quiet": True,
        "no_warnings": True,
        "progress_hooks": [progress_hook],
        "postprocessor_hooks": [postprocessor_hook],
        "concurrent_fragment_downloads": 4,
    }
    if FFMPEG_DIR:
        ydl_opts["ffmpeg_location"] = str(FFMPEG_DIR)

    if req.mode == "audio":
        ydl_opts["format"] = "bestaudio/best"
        postprocessors.append(
            {
                "key": "FFmpegExtractAudio",
                "preferredcodec": req.format,
                "preferredquality": req.quality,
            }
        )
        if req.embed_metadata:
            postprocessors.append({"key": "FFmpegMetadata", "add_metadata": True})
        if req.embed_thumbnail and req.format in ("mp3", "m4a", "opus", "flac"):
            ydl_opts["writethumbnail"] = True
            postprocessors.append({"key": "EmbedThumbnail"})
    else:
        if req.quality == "best":
            ydl_opts["format"] = "bestvideo+bestaudio/best"
        else:
            h = req.quality
            ydl_opts["format"] = (
                f"bestvideo[height<={h}]+bestaudio/best[height<={h}]/best"
            )
        ydl_opts["merge_output_format"] = req.format
        if req.embed_metadata:
            postprocessors.append({"key": "FFmpegMetadata", "add_metadata": True})
        if req.subtitle_lang and req.subtitle_lang != "none":
            ydl_opts["writesubtitles"] = True
            ydl_opts["writeautomaticsub"] = True
            ydl_opts["subtitleslangs"] = [req.subtitle_lang]
            postprocessors.append({"key": "FFmpegEmbedSubtitle"})

    if postprocessors:
        ydl_opts["postprocessors"] = postprocessors

    if trim_active and req.start_time is not None and req.end_time is not None:
        ydl_opts["download_ranges"] = download_range_func(
            None, [(float(req.start_time), float(req.end_time))]
        )
        ydl_opts["force_keyframes_at_cuts"] = True

    try:
        update_task(status="downloading", percent=0.0, stage_label="준비 중...")
        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            info = ydl.extract_info(req.url, download=True)
            if not req.title and info and info.get("title"):
                update_task(title=info.get("title"))

        # Resolve final output file
        resolved: Optional[Path] = None
        for fp in reversed(final_filepath):
            p = Path(fp)
            if p.exists():
                resolved = p
                break
            alt = p.with_suffix(f".{req.format}")
            if alt.exists():
                resolved = alt
                break

        if not resolved and "%(" not in base_name:
            guess = Path(outtmpl.replace(".%(ext)s", f".{req.format}"))
            if guess.exists():
                resolved = guess

        if resolved and resolved.exists():
            if req.audio_fade or req.normalize_audio or abs(req.speed - 1.0) > 0.01:
                update_task(
                    status="processing",
                    percent=99.5,
                    stage_label="오디오/배속 효과 적용 중...",
                )
                resolved = apply_ffmpeg_effects(
                    input_path=resolved,
                    mode=req.mode,
                    fmt=req.format,
                    quality=req.quality,
                    audio_fade=req.audio_fade,
                    normalize_audio=req.normalize_audio,
                    speed=req.speed,
                    clip_duration=clip_duration,
                )

            size = resolved.stat().st_size
            update_task(
                status="completed",
                percent=100.0,
                stage_label="완료",
                file_path=str(resolved),
                filename=resolved.name,
                file_size=size,
                download_speed=0,
                eta=0,
            )
        else:
            update_task(
                status="completed",
                percent=100.0,
                stage_label="완료 (폴더 확인)",
                file_path=str(out_dir),
                filename=out_dir.name,
                download_speed=0,
                eta=0,
            )
    except DownloadCancelled as exc:
        update_task(status="cancelled", stage_label="취소됨", error=str(exc))
    except Exception as exc:
        update_task(status="error", stage_label="오류 발생", error=str(exc))
    finally:
        cancel_flags.pop(task_id, None)
        save_history()


@app.post("/api/download")
def start_download(req: DownloadRequest) -> Dict[str, Any]:
    task_id = uuid.uuid4().hex[:10]
    trim_label = None
    if (
        req.trim_enabled
        and req.start_time is not None
        and req.end_time is not None
        and req.end_time > req.start_time
    ):
        trim_label = f"{format_time_tag(req.start_time).replace('-', ':')} ~ {format_time_tag(req.end_time).replace('-', ':')}"

    task = {
        "id": task_id,
        "url": req.url,
        "title": req.title or req.custom_filename or req.url,
        "thumbnail": req.thumbnail or "",
        "mode": req.mode,
        "format": req.format,
        "quality": req.quality,
        "trim_label": trim_label,
        "speed": req.speed,
        "audio_fade": req.audio_fade,
        "normalize_audio": req.normalize_audio,
        "status": "queued",
        "percent": 0.0,
        "download_speed": 0,
        "eta": None,
        "stage_label": "대기 중...",
        "file_path": None,
        "filename": None,
        "file_size": 0,
        "error": None,
        "created_at": time.time(),
    }
    with tasks_lock:
        tasks[task_id] = task

    worker = threading.Thread(target=run_download_job, args=(task_id, req), daemon=True)
    worker.start()
    return task


@app.get("/api/tasks")
def list_tasks() -> List[Dict[str, Any]]:
    with tasks_lock:
        return sorted(
            tasks.values(), key=lambda x: x.get("created_at", 0), reverse=True
        )


@app.post("/api/tasks/{task_id}/cancel")
def cancel_task(task_id: str) -> Dict[str, Any]:
    with tasks_lock:
        if task_id not in tasks:
            raise HTTPException(status_code=404, detail="작업을 찾을 수 없습니다.")
    cancel_flags[task_id] = True
    return {"ok": True}


@app.delete("/api/tasks/{task_id}")
def delete_task(task_id: str, delete_file: bool = False) -> Dict[str, Any]:
    with tasks_lock:
        task = tasks.pop(task_id, None)
    if not task:
        raise HTTPException(status_code=404, detail="작업을 찾을 수 없습니다.")
    if delete_file and task.get("file_path"):
        p = Path(task["file_path"])
        if p.is_file():
            p.unlink(missing_ok=True)
    save_history()
    return {"ok": True}


@app.get("/api/files/{task_id}")
def serve_file(task_id: str) -> FileResponse:
    with tasks_lock:
        task = tasks.get(task_id)
    if not task or not task.get("file_path"):
        raise HTTPException(status_code=404, detail="파일을 찾을 수 없습니다.")
    p = Path(task["file_path"])
    if not p.is_file():
        raise HTTPException(status_code=404, detail="파일이 디스크에 존재하지 않습니다.")
    return FileResponse(str(p), filename=p.name)


@app.post("/api/open-folder")
def open_folder(req: OpenFolderRequest) -> Dict[str, Any]:
    target = req.path
    if not target and req.task_id:
        with tasks_lock:
            task = tasks.get(req.task_id)
            if task:
                target = task.get("file_path")
    if not target:
        target = load_settings()["download_dir"]

    p = Path(target)
    if p.is_file():
        norm = os.path.normpath(str(p.resolve()))
        subprocess.Popen(f'explorer.exe /select,"{norm}"')
        return {"ok": True, "opened": norm}
    elif p.is_dir():
        norm = os.path.normpath(str(p.resolve()))
        os.startfile(norm)
        return {"ok": True, "opened": norm}
    else:
        fallback = Path(load_settings()["download_dir"])
        fallback.mkdir(parents=True, exist_ok=True)
        norm = os.path.normpath(str(fallback.resolve()))
        os.startfile(norm)
        return {"ok": True, "opened": norm}


class EditRequest(BaseModel):
    file_id: str
    output_mode: str = "video"  # "video" | "audio" | "gif"
    format: str = "mp4"
    quality: str = "original"
    trim_enabled: bool = False
    start_time: Optional[float] = None
    end_time: Optional[float] = None
    speed: float = 1.0
    volume: float = 1.0
    mute: bool = False
    audio_fade: bool = False
    normalize_audio: bool = False
    bass_boost: bool = False
    aspect_crop: str = "original"  # original | 16:9 | 9:16 | 1:1 | 4:3
    rotate: int = 0  # 0 | 90 | 180 | 270
    flip_h: bool = False
    custom_filename: Optional[str] = None


def probe_media_file(path: Path) -> Dict[str, Any]:
    cmd = [
        "ffprobe",
        "-v",
        "quiet",
        "-print_format",
        "json",
        "-show_format",
        "-show_streams",
        str(path),
    ]
    proc = subprocess.run(cmd, capture_output=True, text=True, creationflags=NO_WINDOW)
    if proc.returncode != 0:
        raise RuntimeError("미디어 파일 정보를 읽을 수 없습니다.")
    data = json.loads(proc.stdout or "{}")
    streams = data.get("streams") or []
    fmt_info = data.get("format") or {}

    video_stream = next(
        (
            s
            for s in streams
            if s.get("codec_type") == "video"
            and not (s.get("disposition") or {}).get("attached_pic")
        ),
        None,
    )
    audio_stream = next((s for s in streams if s.get("codec_type") == "audio"), None)
    duration = float(fmt_info.get("duration") or 0)
    if duration <= 0 and video_stream and video_stream.get("duration"):
        duration = float(video_stream["duration"])
    if duration <= 0 and audio_stream and audio_stream.get("duration"):
        duration = float(audio_stream["duration"])

    media_type = "video" if video_stream else "audio"
    return {
        "filename": path.name,
        "path": str(path),
        "media_type": media_type,
        "has_video": video_stream is not None,
        "has_audio": audio_stream is not None,
        "duration": round(duration, 2),
        "width": int(video_stream.get("width") or 0) if video_stream else 0,
        "height": int(video_stream.get("height") or 0) if video_stream else 0,
        "size": path.stat().st_size,
    }


def register_editor_file(path: Path) -> Dict[str, Any]:
    info = probe_media_file(path)
    file_id = uuid.uuid4().hex[:10]
    editor_files[file_id] = str(path.resolve())
    info["file_id"] = file_id
    info["preview_url"] = f"/api/editor/media/{file_id}"
    return info


@app.post("/api/editor/pick-file")
def editor_pick_file() -> Dict[str, Any]:
    try:
        import tkinter as tk
        from tkinter import filedialog

        root = tk.Tk()
        root.withdraw()
        root.attributes("-topmost", True)
        root.update()
        chosen = filedialog.askopenfilename(
            initialdir=load_settings()["download_dir"],
            title="편집할 영상 또는 음원 파일을 선택하세요",
            filetypes=[
                (
                    "영상/음원 파일",
                    "*.mp4 *.mkv *.webm *.mov *.avi *.mp3 *.m4a *.wav *.flac *.ogg *.opus",
                ),
                ("모든 파일", "*.*"),
            ],
            parent=root,
        )
        root.destroy()
        if not chosen:
            return {"cancelled": True}
        return register_editor_file(Path(chosen))
    except Exception as exc:
        raise HTTPException(status_code=500, detail=str(exc))


@app.post("/api/editor/from-task/{task_id}")
def editor_from_task(task_id: str) -> Dict[str, Any]:
    with tasks_lock:
        task = tasks.get(task_id)
    if not task or not task.get("file_path"):
        raise HTTPException(status_code=404, detail="파일을 찾을 수 없습니다.")
    p = Path(task["file_path"])
    if not p.is_file():
        raise HTTPException(status_code=404, detail="디스크에 파일이 없습니다.")
    try:
        return register_editor_file(p)
    except Exception as exc:
        raise HTTPException(status_code=400, detail=str(exc))


@app.get("/api/editor/media/{file_id}")
def editor_serve_media(file_id: str) -> FileResponse:
    fp = editor_files.get(file_id)
    if not fp or not Path(fp).is_file():
        raise HTTPException(status_code=404, detail="편집 파일을 찾을 수 없습니다.")
    p = Path(fp)
    return FileResponse(str(p), filename=p.name)


def run_edit_job(task_id: str, input_path: Path, media_info: Dict[str, Any], req: EditRequest) -> None:
    def update_task(**kwargs: Any) -> None:
        with tasks_lock:
            if task_id in tasks:
                tasks[task_id].update(kwargs)

    out_dir = Path(load_settings()["download_dir"]).expanduser()
    out_dir.mkdir(parents=True, exist_ok=True)

    trim_active = (
        req.trim_enabled
        and req.start_time is not None
        and req.end_time is not None
        and req.end_time > req.start_time
    )
    src_dur = float(media_info.get("duration") or 0)
    clip_dur = (req.end_time - req.start_time) if trim_active else src_dur
    speed = max(0.5, min(2.0, float(req.speed or 1.0)))
    needs_speed = abs(speed - 1.0) > 0.01
    expected_out_dur = max(0.5, (clip_dur / speed) if clip_dur > 0 else 1.0)

    ext = "gif" if req.output_mode == "gif" else req.format.lower()
    if req.custom_filename and req.custom_filename.strip():
        base_name = sanitize_filename(req.custom_filename.strip())
    else:
        base_name = sanitize_filename(f"{input_path.stem}_편집")

    out_path = out_dir / f"{base_name}.{ext}"
    counter = 1
    while out_path.exists():
        out_path = out_dir / f"{base_name} ({counter}).{ext}"
        counter += 1

    cmd = ["ffmpeg", "-y"]
    if trim_active and req.start_time is not None:
        cmd += ["-ss", f"{req.start_time:.3f}"]
    cmd += ["-i", str(input_path)]
    if trim_active and req.start_time is not None and req.end_time is not None:
        cmd += ["-t", f"{max(0.1, req.end_time - req.start_time):.3f}"]

    vf_parts: List[str] = []
    af_parts: List[str] = []

    if req.output_mode in ("video", "gif") and media_info.get("has_video"):
        if req.rotate == 90:
            vf_parts.append("transpose=1")
        elif req.rotate == 180:
            vf_parts.append("transpose=1,transpose=1")
        elif req.rotate == 270:
            vf_parts.append("transpose=2")

        if req.flip_h:
            vf_parts.append("hflip")

        crop_map = {
            "16:9": "crop='min(iw,ih*16/9)':'min(ih,iw*9/16)'",
            "9:16": "crop='min(iw,ih*9/16)':'min(ih,iw*16/9)'",
            "1:1": "crop='min(iw,ih)':'min(iw,ih)'",
            "4:3": "crop='min(iw,ih*4/3)':'min(ih,iw*3/4)'",
        }
        if req.aspect_crop in crop_map:
            vf_parts.append(crop_map[req.aspect_crop])

        if req.output_mode == "gif":
            vf_parts.append("fps=15,scale=480:-1:flags=lanczos")
        elif req.quality in ("1080", "720", "480"):
            vf_parts.append(f"scale=-2:'min({req.quality},ih)'")

        if needs_speed:
            vf_parts.append(f"setpts={1.0 / speed:.5f}*PTS")

        # Ensure even dimensions for H.264/VP9
        if req.output_mode == "video" and vf_parts:
            vf_parts.append("scale=trunc(iw/2)*2:trunc(ih/2)*2")

    use_audio = (
        req.output_mode != "gif"
        and not req.mute
        and media_info.get("has_audio")
    )
    if use_audio:
        if needs_speed:
            af_parts.append(build_atempo_filter(speed))
        if abs(req.volume - 1.0) > 0.01:
            af_parts.append(f"volume={max(0.0, min(3.0, req.volume)):.2f}")
        if req.bass_boost:
            af_parts.append("equalizer=f=80:width_type=h:width=100:g=6")
        if req.normalize_audio:
            af_parts.append("loudnorm=I=-14:TP=-1.5:LRA=11")
        if req.audio_fade:
            fade_len = 1.2
            af_parts.append(f"afade=t=in:st=0:d={fade_len}")
            if expected_out_dur > fade_len * 2.2:
                af_parts.append(
                    f"afade=t=out:st={max(0.0, expected_out_dur - fade_len):.2f}:d={fade_len}"
                )

    if req.output_mode == "audio":
        cmd += ["-vn"]
        if af_parts:
            cmd += ["-af", ",".join(af_parts)]
        bitrate = req.quality if req.quality in ("320", "256", "192", "128") else "320"
        if ext == "mp3":
            cmd += ["-c:a", "libmp3lame", "-b:a", f"{bitrate}k"]
        elif ext == "m4a":
            cmd += ["-c:a", "aac", "-b:a", f"{bitrate}k"]
        elif ext == "opus":
            cmd += ["-c:a", "libopus", "-b:a", f"{bitrate}k"]
        elif ext == "flac":
            cmd += ["-c:a", "flac"]
        elif ext == "wav":
            cmd += ["-c:a", "pcm_s16le"]
    elif req.output_mode == "gif":
        cmd += ["-an", "-vf", ",".join(vf_parts)]
    else:
        if vf_parts:
            cmd += ["-vf", ",".join(vf_parts)]
        if ext == "webm":
            cmd += ["-c:v", "libvpx-vp9", "-crf", "30", "-b:v", "0"]
        else:
            cmd += ["-c:v", "libx264", "-preset", "fast", "-crf", "20"]
        if not use_audio:
            cmd += ["-an"]
        else:
            if af_parts:
                cmd += ["-af", ",".join(af_parts)]
            cmd += ["-c:a", "libopus" if ext == "webm" else "aac", "-b:a", "192k"]

    cmd += ["-progress", "pipe:1", "-nostats", str(out_path)]

    try:
        update_task(status="processing", percent=1.0, stage_label="편집 변환 중...")
        proc = subprocess.Popen(
            cmd,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            encoding="utf-8",
            errors="replace",
            creationflags=NO_WINDOW,
        )
        assert proc.stdout is not None
        tail_lines: List[str] = []
        for line in proc.stdout:
            if cancel_flags.get(task_id):
                proc.terminate()
                raise DownloadCancelled("편집 작업을 취소했습니다.")
            stripped = line.strip()
            if stripped.startswith("out_time_us="):
                try:
                    us = int(stripped.split("=", 1)[1].strip())
                    pct = min(99.0, (us / 1_000_000.0) / expected_out_dur * 100.0)
                    update_task(percent=round(max(0.0, pct), 1), stage_label="편집 변환 중...")
                except ValueError:
                    pass
            elif stripped and "=" not in stripped[:20]:
                tail_lines.append(stripped)
                if len(tail_lines) > 15:
                    tail_lines.pop(0)
        proc.wait()
        if proc.returncode != 0 or not out_path.exists():
            out_path.unlink(missing_ok=True)
            raise RuntimeError(f"편집 변환 실패: {' | '.join(tail_lines[-5:])}")

        update_task(
            status="completed",
            percent=100.0,
            stage_label="편집 완료",
            file_path=str(out_path),
            filename=out_path.name,
            file_size=out_path.stat().st_size,
        )
    except DownloadCancelled as exc:
        out_path.unlink(missing_ok=True)
        update_task(status="cancelled", stage_label="취소됨", error=str(exc))
    except Exception as exc:
        update_task(status="error", stage_label="오류 발생", error=str(exc))
    finally:
        cancel_flags.pop(task_id, None)
        save_history()


@app.post("/api/editor/process")
def editor_process(req: EditRequest) -> Dict[str, Any]:
    fp = editor_files.get(req.file_id)
    if not fp or not Path(fp).is_file():
        raise HTTPException(status_code=404, detail="편집할 파일을 먼저 불러와 주세요.")
    input_path = Path(fp)
    media_info = probe_media_file(input_path)

    task_id = uuid.uuid4().hex[:10]
    trim_label = None
    if (
        req.trim_enabled
        and req.start_time is not None
        and req.end_time is not None
        and req.end_time > req.start_time
    ):
        trim_label = f"{format_time_tag(req.start_time).replace('-', ':')} ~ {format_time_tag(req.end_time).replace('-', ':')}"

    task = {
        "id": task_id,
        "url": "",
        "title": f"[편집] {req.custom_filename or input_path.stem}",
        "thumbnail": "",
        "mode": "audio" if req.output_mode == "audio" else "video",
        "format": "gif" if req.output_mode == "gif" else req.format,
        "quality": req.quality,
        "trim_label": trim_label,
        "speed": req.speed,
        "status": "queued",
        "percent": 0.0,
        "download_speed": 0,
        "eta": None,
        "stage_label": "편집 준비 중...",
        "file_path": None,
        "filename": None,
        "file_size": 0,
        "error": None,
        "created_at": time.time(),
    }
    with tasks_lock:
        tasks[task_id] = task

    worker = threading.Thread(
        target=run_edit_job, args=(task_id, input_path, media_info, req), daemon=True
    )
    worker.start()
    return task


class SearchRequest(BaseModel):
    query: str
    limit: int = 12


class ClipboardToggleRequest(BaseModel):
    enabled: bool


@app.post("/api/search")
def search_youtube(req: SearchRequest) -> Dict[str, Any]:
    q = req.query.strip()
    if not q:
        raise HTTPException(status_code=400, detail="검색어를 입력해 주세요.")
    limit = max(1, min(20, int(req.limit or 12)))
    ydl_opts = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "extract_flat": True,
    }
    try:
        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            res = ydl.extract_info(f"ytsearch{limit}:{q}", download=False)
    except Exception as exc:
        raise HTTPException(status_code=400, detail=f"유튜브 검색 실패: {exc}")

    items: List[Dict[str, Any]] = []
    for entry in (res or {}).get("entries") or []:
        if not entry:
            continue
        vid = entry.get("id")
        if not vid:
            continue
        thumbs = entry.get("thumbnails") or []
        thumb = entry.get("thumbnail") or (thumbs[-1]["url"] if thumbs else f"https://i.ytimg.com/vi/{vid}/hqdefault.jpg")
        items.append(
            {
                "id": vid,
                "title": entry.get("title") or "제목 없음",
                "uploader": entry.get("uploader") or entry.get("channel") or "YouTube",
                "duration": float(entry.get("duration") or 0),
                "view_count": entry.get("view_count"),
                "thumbnail": thumb,
                "url": f"https://www.youtube.com/watch?v={vid}",
            }
        )
    return {"query": q, "items": items}


@app.get("/api/clipboard/latest")
def get_clipboard_latest() -> Dict[str, Any]:
    with clipboard_lock:
        return dict(clipboard_state)


@app.post("/api/clipboard/dismiss")
def dismiss_clipboard() -> Dict[str, Any]:
    with clipboard_lock:
        clipboard_state["dismissed_seq"] = clipboard_state["seq"]
    return {"ok": True}


@app.post("/api/clipboard/toggle")
def toggle_clipboard(req: ClipboardToggleRequest) -> Dict[str, Any]:
    with clipboard_lock:
        clipboard_state["enabled"] = req.enabled
    settings = load_settings()
    settings["clipboard_watch"] = req.enabled
    save_settings(settings)
    return {"enabled": req.enabled}


class OpenTrimRequest(BaseModel):
    url: str


def _build_yt_overlay_js(port: int) -> str:
    return f"""
(function() {{
  if (window.__ytStudioFabInstalled) return;
  window.__ytStudioFabInstalled = true;
  const API = "http://127.0.0.1:{port}";

  const style = document.createElement("style");
  style.textContent = `
    #yts-fab-wrap {{
      position: fixed; right: 24px; bottom: 24px; z-index: 2147483647;
      display: flex; flex-direction: column; align-items: flex-end; gap: 10px;
      font-family: "Malgun Gothic", -apple-system, sans-serif;
    }}
    #yts-fab-btn {{
      background: #3182f6; color: #fff; border: none; border-radius: 999px;
      height: 50px; padding: 0 20px; font-size: 14px; font-weight: 700;
      cursor: pointer; box-shadow: 0 10px 26px rgba(49,130,246,0.45);
      display: flex; align-items: center; gap: 8px;
    }}
    #yts-fab-btn:hover {{ background: #2272eb; }}
    #yts-fab-menu {{
      display: none; width: 230px; background: #fff; color: #191f28;
      border: 1px solid #e5e8eb; border-radius: 18px; padding: 12px;
      box-shadow: 0 14px 36px rgba(0,0,0,0.22); flex-direction: column; gap: 6px;
    }}
    #yts-fab-menu.open {{ display: flex; }}
    .yts-m-title {{
      font-size: 12px; font-weight: 700; color: #6b7684; padding: 2px 4px 6px;
      white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
    }}
    .yts-m-btn {{
      width: 100%; text-align: left; border: none; border-radius: 11px;
      padding: 10px 12px; font-size: 13px; font-weight: 700; cursor: pointer;
      background: #f2f4f6; color: #191f28;
    }}
    .yts-m-btn.pri {{ background: #e8f3ff; color: #3182f6; }}
    .yts-m-btn:hover {{ filter: brightness(0.95); }}
    #yts-toast {{
      position: fixed; bottom: 86px; right: 24px; z-index: 2147483647;
      background: #191f28; color: #fff; padding: 10px 16px; border-radius: 999px;
      font-size: 13px; font-weight: 700; display: none;
      box-shadow: 0 8px 24px rgba(0,0,0,0.28);
    }}
  `;
  document.head.appendChild(style);

  const wrap = document.createElement("div");
  wrap.id = "yts-fab-wrap";
  wrap.innerHTML = `
    <div id="yts-fab-menu">
      <div id="yts-m-title" class="yts-m-title">현재 유튜브 영상</div>
      <button id="yts-mp3" class="yts-m-btn pri" type="button">🎵 MP3 (320k) 바로 받기</button>
      <button id="yts-mp4" class="yts-m-btn" type="button">🎬 MP4 (1080p) 바로 받기</button>
      <button id="yts-trim" class="yts-m-btn" type="button">✂️ YT Studio에서 구간 자르기</button>
    </div>
    <button id="yts-fab-btn" type="button">⬇ YT Studio 받기</button>
  `;
  document.body.appendChild(wrap);

  const toast = document.createElement("div");
  toast.id = "yts-toast";
  document.body.appendChild(toast);

  let toastTimer = null;
  function showT(msg) {{
    toast.textContent = msg;
    toast.style.display = "block";
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => {{ toast.style.display = "none"; }}, 2600);
  }}

  function isVideoPage() {{
    const u = location.href;
    return u.includes("/watch?") || u.includes("/shorts/") || u.includes("/live/");
  }}

  function refreshState() {{
    const onVid = isVideoPage();
    wrap.style.display = onVid ? "flex" : "none";
    if (onVid) {{
      const t = document.title.replace(/ - YouTube$/, "").trim();
      document.getElementById("yts-m-title").textContent = t || location.href;
    }} else {{
      document.getElementById("yts-fab-menu").classList.remove("open");
    }}
  }}

  document.getElementById("yts-fab-btn").addEventListener("click", () => {{
    document.getElementById("yts-fab-menu").classList.toggle("open");
  }});

  async function quickDl(mode, fmt, qual) {{
    document.getElementById("yts-fab-menu").classList.remove("open");
    const title = document.title.replace(/ - YouTube$/, "").trim();
    showT(fmt.toUpperCase() + " 다운로드를 시작해요...");
    try {{
      await fetch(API + "/api/download", {{
        method: "POST",
        headers: {{ "Content-Type": "application/json" }},
        body: JSON.stringify({{
          url: location.href, title: title || null, mode, format: fmt, quality: qual,
          embed_thumbnail: true, embed_metadata: true
        }})
      }});
      showT("✓ " + fmt.toUpperCase() + " 다운로드 시작됨! YT Studio에서 확인하세요");
    }} catch (e) {{
      showT("다운로드 요청 실패");
    }}
  }}

  document.getElementById("yts-mp3").addEventListener("click", () => quickDl("audio", "mp3", "320"));
  document.getElementById("yts-mp4").addEventListener("click", () => quickDl("video", "mp4", "1080"));
  document.getElementById("yts-trim").addEventListener("click", async () => {{
    document.getElementById("yts-fab-menu").classList.remove("open");
    await fetch(API + "/api/youtube-browser/open-trim", {{
      method: "POST",
      headers: {{ "Content-Type": "application/json" }},
      body: JSON.stringify({{ url: location.href }})
    }});
    showT("✂️ YT Studio 구간 자르기로 보냈어요");
  }});

  setInterval(refreshState, 700);
  refreshState();
}})();
"""


@app.post("/api/youtube-browser/open")
def open_real_youtube_browser() -> Dict[str, Any]:
    global _yt_window
    try:
        import webview

        if _yt_window is not None:
            try:
                _yt_window.show()
                _yt_window.restore()
                return {"ok": True, "reused": True}
            except Exception:
                _yt_window = None

        yt_win = webview.create_window(
            "YouTube · YT Studio",
            "https://www.youtube.com",
            width=1260,
            height=820,
            min_size=(820, 560),
        )
        _yt_window = yt_win

        def on_loaded() -> None:
            try:
                yt_win.evaluate_js(_build_yt_overlay_js(_server_port))
            except Exception:
                pass

        def on_closed() -> None:
            global _yt_window
            _yt_window = None

        yt_win.events.loaded += on_loaded
        yt_win.events.closed += on_closed
        return {"ok": True, "reused": False}
    except Exception:
        webbrowser.open("https://www.youtube.com")
        return {"ok": True, "fallback_browser": True}


@app.post("/api/youtube-browser/open-trim")
def open_trim_in_main(req: OpenTrimRequest) -> Dict[str, Any]:
    if _main_window is not None:
        try:
            safe_url = json.dumps(req.url)
            _main_window.evaluate_js(f"window.openItemForTrim && window.openItemForTrim({safe_url});")
            _main_window.restore()
        except Exception:
            pass
    return {"ok": True}


def find_free_port(start_port: int = 8785, max_tries: int = 20) -> int:
    for port in range(start_port, start_port + max_tries):
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
            try:
                s.bind(("127.0.0.1", port))
                return port
            except OSError:
                continue
    return start_port


def wait_for_server(port: int, timeout: float = 8.0) -> None:
    deadline = time.time() + timeout
    while time.time() < deadline:
        try:
            with socket.create_connection(("127.0.0.1", port), timeout=0.2):
                return
        except OSError:
            time.sleep(0.08)


if __name__ == "__main__":
    import uvicorn

    port = find_free_port(8785)
    _server_port = port
    url = f"http://127.0.0.1:{port}"
    use_desktop = IS_FROZEN or "--desktop" in sys.argv

    if use_desktop:
        config = uvicorn.Config(
            app, host="127.0.0.1", port=port, log_config=None, access_log=False
        )
        server = uvicorn.Server(config)
        srv_thread = threading.Thread(target=server.run, daemon=True)
        srv_thread.start()
        wait_for_server(port)

        try:
            import webview

            _main_window = webview.create_window(
                "YT Studio",
                url,
                width=1180,
                height=840,
                min_size=(860, 620),
                background_color="#f2f4f6",
            )
            webview.start()
            server.should_exit = True
            os._exit(0)
        except Exception:
            webbrowser.open(url)
            srv_thread.join()
    else:
        if "--open" in sys.argv:
            threading.Timer(1.2, lambda: webbrowser.open(url)).start()
        uvicorn.run(app, host="127.0.0.1", port=port, log_level="warning")
