import os, sys, threading, subprocess, tkinter as tk
from tkinter import ttk, messagebox
import yt_dlp

BASE = getattr(sys, "_MEIPASS", os.path.dirname(os.path.abspath(__file__)))
os.environ["PATH"] = BASE + os.pathsep + os.environ["PATH"]
OUT = os.path.join(os.path.expanduser("~"), "Downloads")
NOWIN = getattr(subprocess, "CREATE_NO_WINDOW", 0)

root = tk.Tk(); root.title("직통 영상 플레이어"); root.geometry("560x190")
url, status, up = tk.StringVar(), tk.StringVar(value="링크를 붙여넣으세요"), tk.BooleanVar()

def say(t): root.after(0, status.set, t)

def extract(link, opts, download=False):
    tw = any(h in link for h in ("twitter.com/", "x.com/"))
    if tw: opts = {**opts, "format": "b[protocol=https]/bv*+ba/b", "playlist_items": "1"}
    def go(o):
        with yt_dlp.YoutubeDL(o) as y:
            info = y.extract_info(link, download=download)
        return next(iter(info["entries"])) if info.get("entries") is not None else info
    try: return go(opts)
    except Exception:
        if not tw: raise
        return go({**opts, "extractor_args": {"twitter": {"api": ["syndication"]}}})

def copy(link):
    info = extract(link, {"format": "b/bv*+ba", "noplaylist": True})
    text = "\n".join(f["url"] for f in info.get("requested_formats") or [info])
    root.after(0, lambda: (root.clipboard_clear(), root.clipboard_append(text)))
    say("직접 주소를 복사했습니다")

def play(link):
    opts = {"format": "bv*+ba/b", "format_sort": ["res:1080", "vcodec:h264"], "noplaylist": True}
    info = extract(link, opts)
    cmd = ["ffmpeg", "-loglevel", "error"]
    for f in info.get("requested_formats") or [info]:
        head = "".join(f"{k}: {v}\r\n" for k, v in f.get("http_headers", {}).items())
        cmd += ["-headers", head, "-i", f["url"]]
    cmd += ["-c", "copy", "-f", "matroska", "pipe:1"]
    src = subprocess.Popen(cmd, stdout=subprocess.PIPE, creationflags=NOWIN)
    say("재생 중 (창에서 Space: 일시정지, F: 전체화면)")
    subprocess.run(["ffplay", "-autoexit", "-loglevel", "error", "-x", "1280", "-"], stdin=src.stdout, creationflags=NOWIN)
    src.kill(); say("재생 종료")

def download(link):
    def hook(d):
        if d["status"] == "downloading": say("받는 중 " + d.get("_percent_str", ""))
    opts = {"format": "bv*+ba/b", "merge_output_format": "mkv", "noplaylist": True,
            "outtmpl": os.path.join(OUT, "%(title).50B [%(id)s].%(ext)s"),
            "ffmpeg_location": BASE if hasattr(sys, "_MEIPASS") else None, "progress_hooks": [hook]}
    info = extract(link, opts, download=True)
    path = info["requested_downloads"][0]["filepath"]
    if up.get() and (info.get("height") or 0) < 2160:
        say("4K로 업스케일 중... 오래 걸립니다")
        subprocess.run(["ffmpeg", "-y", "-i", path, "-vf", "scale=-2:2160:flags=lanczos,unsharp=5:5:0.6",
                        "-c:v", "libx264", "-crf", "18", "-c:a", "copy", os.path.splitext(path)[0] + "_4K.mkv"],
                       check=True, creationflags=NOWIN)
    say("저장 완료: " + OUT)

def run(fn):
    link = url.get().strip()
    if not link.startswith("http"): return messagebox.showwarning("확인", "http로 시작하는 링크를 넣어주세요")
    def work():
        try: say("분석 중..."); fn(link)
        except Exception as e: say("실패: " + str(e)[:200])
    threading.Thread(target=work, daemon=True).start()

ttk.Entry(root, textvariable=url).pack(fill="x", padx=12, pady=12)
bar = ttk.Frame(root); bar.pack()
ttk.Button(bar, text="▶ 바로 재생", command=lambda: run(play)).pack(side="left", padx=6)
ttk.Button(bar, text="⬇ 최고화질 다운로드", command=lambda: run(download)).pack(side="left", padx=6)
ttk.Button(bar, text="주소 복사", command=lambda: run(copy)).pack(side="left", padx=6)
ttk.Checkbutton(root, text="다운로드 후 4K 업스케일", variable=up).pack(pady=8)
ttk.Label(root, textvariable=status, wraplength=530).pack()
root.mainloop()
