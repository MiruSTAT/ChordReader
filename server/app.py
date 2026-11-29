"""
Chord Reader server (runs on your own PC).

API
  GET  /health                  -> {"ok": true, "queue": n, "lyrics_ai": true|false}
  POST /analyze  (file, mode, quiet) -> {"job_id": "..."}  mode = standard | vocal_removal, quiet = 1|0
  POST /lyrics   (file, title, duration, source, model) -> {"job_id": "..."}
                                   source = db (lyrics database only) | ai | auto (db, then AI)
                                   db needs no file (only title + duration)
  GET  /job/{job_id}            -> {"status", "progress", "message", "result"?}

Requests through the internet tunnel (see remote.py) need header X-Access-Code.

Why a job queue: one song takes minutes on a free CPU, longer than a phone keeps
an HTTP request open. So the phone uploads, gets a job id, and checks back.
"""
import os

# torch and the Whisper engine both bring an OpenMP library on Windows; allow both to load
os.environ.setdefault("KMP_DUPLICATE_LIB_OK", "TRUE")
os.environ.setdefault("HF_HUB_DISABLE_SYMLINKS_WARNING", "1")

import hashlib
import json
import queue
import shutil
import tempfile
import threading
import time
import traceback
import uuid

from fastapi import FastAPI, File, Form, HTTPException, Request, UploadFile
from fastapi.responses import JSONResponse

import analysis
import lyrics
import remote

# Results are kept next to the server (server/cache/) so you can open them on the PC.
CACHE_DIR = os.environ.get("CR_CACHE", os.path.join(os.path.dirname(os.path.abspath(__file__)), "cache"))
os.makedirs(CACHE_DIR, exist_ok=True)
MAX_UPLOAD = 200 * 1024 * 1024          # 200 MB
MAX_SECONDS = 15 * 60                   # 15-minute songs max

app = FastAPI(title="Chord Reader")
jobs = {}
work_q = queue.Queue()


@app.middleware("http")
async def check_code(request: Request, call_next):
    # Home Wi-Fi: open. Through the internet tunnel: the connection code is required.
    if remote.came_through_tunnel(request.headers) and not remote.code_ok(request.headers):
        return JSONResponse({"detail": "Wrong connection code. Check it in the app Settings."}, status_code=401)
    return await call_next(request)


@app.on_event("startup")
def startup():
    remote.start(int(os.environ.get("CR_PORT", "7860")))


@app.on_event("shutdown")
def shutdown():
    remote.stop()


def worker():
    # One job at a time: the PC's CPU does all the work.
    while True:
        job_id, path, run, cache_file = work_q.get()
        job = jobs[job_id]

        def progress(p, msg):
            job["progress"], job["message"] = int(p), msg

        try:
            job["status"] = "running"
            result = run(path, progress)
            with open(cache_file, "w", encoding="utf-8") as f:
                json.dump(result, f, ensure_ascii=False)
            job["result"], job["status"], job["progress"] = result, "done", 100
        except lyrics.LyricsError as e:
            job["status"], job["message"] = "error", str(e)
        except Exception as e:
            traceback.print_exc()
            job["status"], job["message"] = "error", f"Failed: {e}"
        finally:
            job["finished"] = time.time()
            shutil.rmtree(os.path.dirname(path), ignore_errors=True)
            work_q.task_done()


threading.Thread(target=worker, daemon=True).start()


def cleanup_jobs():
    # forget finished jobs after 6 hours (running / waiting jobs are kept)
    cutoff = time.time() - 6 * 3600
    for k in [k for k, v in jobs.items() if v.get("finished", time.time()) < cutoff]:
        jobs.pop(k, None)


async def save_upload(file):
    """Save the upload to a temp folder. Returns (path, sha256)."""
    tmpdir = tempfile.mkdtemp(prefix="up_")
    path = os.path.join(tmpdir, "input" + os.path.splitext(file.filename or "")[1][:8])
    h = hashlib.sha256()
    size = 0
    with open(path, "wb") as out:
        while chunk := await file.read(1024 * 1024):
            size += len(chunk)
            if size > MAX_UPLOAD:
                shutil.rmtree(tmpdir, ignore_errors=True)
                raise HTTPException(413, "File too large (max 200 MB)")
            h.update(chunk)
            out.write(chunk)
    return path, h.hexdigest()


def queue_job(path, run, cache_file):
    """Answer from the cache if this was done before, else put the job in line."""
    job_id = uuid.uuid4().hex[:12]
    if os.path.exists(cache_file):                 # same song done before: instant
        with open(cache_file, encoding="utf-8") as f:
            jobs[job_id] = {"status": "done", "progress": 100, "message": "Done (cached)",
                            "result": json.load(f), "created": time.time(), "finished": time.time()}
        shutil.rmtree(os.path.dirname(path), ignore_errors=True)
        return {"job_id": job_id}
    jobs[job_id] = {"status": "queued", "progress": 0,
                    "message": f"Waiting in line ({work_q.qsize()} ahead)",
                    "result": None, "created": time.time()}
    work_q.put((job_id, path, run, cache_file))
    return {"job_id": job_id}


@app.get("/")
@app.get("/health")
def health():
    return {"ok": True, "queue": work_q.qsize(), "lyrics_ai": lyrics.ai_available()}


@app.post("/analyze")
async def analyze(file: UploadFile = File(...), mode: str = Form("standard"), quiet: str = Form("1")):
    if mode not in ("standard", "vocal_removal"):
        mode = "standard"
    cleanup_jobs()
    path, digest = await save_upload(file)
    tmpdir = os.path.dirname(path)
    quiet_on = quiet not in ("0", "false", "off")
    cache_file = os.path.join(CACHE_DIR, f"{digest}_{mode}{'' if quiet_on else '_loud'}_v3.json")
    if os.path.exists(cache_file):
        return queue_job(path, None, cache_file)

    try:
        dur = float(analysis.sf.info(path).duration)
    except Exception:
        dur = 0.0                                   # unknown container (mp4 etc.) -> ffmpeg handles it
    if dur > MAX_SECONDS:
        shutil.rmtree(tmpdir, ignore_errors=True)
        raise HTTPException(413, "Song too long (max 15 minutes)")

    return queue_job(path, lambda p, prog: analysis.analyse(p, mode, prog, quiet_on), cache_file)


@app.post("/lyrics")
async def get_lyrics(file: UploadFile = File(None), title: str = Form(""), duration: float = Form(0.0),
                     source: str = Form("db"), model: str = Form("large-v3")):
    if source not in ("auto", "ai", "db"):
        source = "db"
    if model not in lyrics.MODELS:
        model = "large-v3"
    cleanup_jobs()
    if source == "db":
        # database search only needs the name + length; the cache key is the search itself
        path = os.path.join(tempfile.mkdtemp(prefix="up_"), "none")
        key = hashlib.sha256(f"{title.strip().lower()}|{round(duration)}".encode("utf-8")).hexdigest()
        cache_file = os.path.join(CACHE_DIR, f"{key}_lyrics_db_v2.json")
        return queue_job(path, lambda p, prog: lyrics.get_lyrics(None, title, duration, "db", model, prog), cache_file)
    if file is None:
        raise HTTPException(400, "The song file is missing.")
    path, digest = await save_upload(file)
    cache_file = os.path.join(CACHE_DIR, f"{digest}_lyrics_{source}_{model}_{'groq' if lyrics.groq_key() else 'local'}_v3.json")
    return queue_job(path, lambda p, prog: lyrics.get_lyrics(p, title, duration, source, model, prog), cache_file)


@app.get("/job/{job_id}")
def job_status(job_id: str):
    job = jobs.get(job_id)
    if not job:
        raise HTTPException(404, "Job not found (server may have restarted). Please try again.")
    return {k: job[k] for k in ("status", "progress", "message", "result")}
