"""
Chord Reader server (runs on your own PC).

API
  GET  /health                  -> {"ok": true}
  POST /analyze  (file, mode)   -> {"job_id": "..."}      mode = standard | vocal_removal
  GET  /job/{job_id}            -> {"status", "progress", "message", "result"?}

Why a job queue: one song takes minutes on a free CPU, longer than a phone keeps
an HTTP request open. So the phone uploads, gets a job id, and checks back.
"""
import hashlib
import json
import os
import queue
import shutil
import tempfile
import threading
import time
import traceback
import uuid

from fastapi import FastAPI, File, Form, HTTPException, UploadFile

import analysis

# Results are kept next to the server (server/cache/) so you can open them on the PC.
CACHE_DIR = os.environ.get("CR_CACHE", os.path.join(os.path.dirname(os.path.abspath(__file__)), "cache"))
os.makedirs(CACHE_DIR, exist_ok=True)
MAX_UPLOAD = 200 * 1024 * 1024          # 200 MB
MAX_SECONDS = 15 * 60                   # 15-minute songs max

app = FastAPI(title="Chord Reader")
jobs = {}
work_q = queue.Queue()


def worker():
    # One job at a time: the free CPU only has 2 cores.
    while True:
        job_id, path, mode, cache_file = work_q.get()
        job = jobs[job_id]

        def progress(p, msg):
            job["progress"], job["message"] = int(p), msg

        try:
            job["status"] = "running"
            result = analysis.analyse(path, mode, progress)
            with open(cache_file, "w") as f:
                json.dump(result, f)
            job["result"], job["status"] = result, "done"
        except Exception as e:
            traceback.print_exc()
            job["status"], job["message"] = "error", f"Analysis failed: {e}"
        finally:
            shutil.rmtree(os.path.dirname(path), ignore_errors=True)
            work_q.task_done()


threading.Thread(target=worker, daemon=True).start()


def cleanup_jobs():
    cutoff = time.time() - 6 * 3600
    for k in [k for k, v in jobs.items() if v["created"] < cutoff]:
        jobs.pop(k, None)


@app.get("/")
@app.get("/health")
def health():
    return {"ok": True, "queue": work_q.qsize()}


@app.post("/analyze")
async def analyze(file: UploadFile = File(...), mode: str = Form("standard")):
    if mode not in ("standard", "vocal_removal"):
        mode = "standard"
    cleanup_jobs()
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

    job_id = uuid.uuid4().hex[:12]
    cache_file = os.path.join(CACHE_DIR, f"{h.hexdigest()}_{mode}_v2.json")
    if os.path.exists(cache_file):                 # same song analysed before: instant
        with open(cache_file) as f:
            jobs[job_id] = {"status": "done", "progress": 100, "message": "Done (cached)",
                            "result": json.load(f), "created": time.time()}
        shutil.rmtree(tmpdir, ignore_errors=True)
        return {"job_id": job_id}

    try:
        dur = float(analysis.sf.info(path).duration)
    except Exception:
        dur = 0.0                                   # unknown container (mp4 etc.) -> ffmpeg handles it
    if dur > MAX_SECONDS:
        shutil.rmtree(tmpdir, ignore_errors=True)
        raise HTTPException(413, "Song too long (max 15 minutes)")

    jobs[job_id] = {"status": "queued", "progress": 0,
                    "message": f"Waiting in line ({work_q.qsize()} ahead)",
                    "result": None, "created": time.time()}
    work_q.put((job_id, path, mode, cache_file))
    return {"job_id": job_id}


@app.get("/job/{job_id}")
def job_status(job_id: str):
    job = jobs.get(job_id)
    if not job:
        raise HTTPException(404, "Job not found (server may have restarted). Please try again.")
    return {k: job[k] for k in ("status", "progress", "message", "result")}
