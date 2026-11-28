"""
Use the app away from home Wi-Fi (free).

  1. cloudflared.exe opens a Cloudflare "quick tunnel": a public https address that
     forwards to this server. Free, no account. The address changes every restart.
  2. We post the new address to a private ntfy.sh topic named after the connection code.
     The app reads the newest address from there, so nobody has to retype it.
  3. Requests that come through the tunnel must send the connection code
     (header X-Access-Code). Requests from home Wi-Fi don't need it.

The connection code is made once and kept in server/config.json.
"""
import json
import os
import re
import secrets
import subprocess
import threading
import time
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
CONFIG = os.path.join(HERE, "config.json")
CLOUDFLARED = os.path.join(HERE, "cloudflared.exe" if os.name == "nt" else "cloudflared")
ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"    # no 0/o/1/l/i: easy to read and type

state = {"url": None, "proc": None}


def load_config():
    cfg = {}
    if os.path.exists(CONFIG):
        try:
            with open(CONFIG) as f:
                cfg = json.load(f)
        except Exception:
            cfg = {}
    if not cfg.get("code"):
        raw = "".join(secrets.choice(ALPHABET) for _ in range(12))
        cfg["code"] = f"{raw[:4]}-{raw[4:8]}-{raw[8:]}"
        with open(CONFIG, "w") as f:
            json.dump(cfg, f, indent=2)
    return cfg


CODE = load_config()["code"]
TOPIC = "chordreader-" + CODE


def came_through_tunnel(headers):
    """Cloudflare adds Cf-Connecting-Ip to every request it forwards."""
    return "cf-connecting-ip" in headers or "cf-ray" in headers


def code_ok(headers):
    return secrets.compare_digest(headers.get("x-access-code", "").strip().lower(), CODE)


def publish(url):
    """Post the tunnel address to ntfy.sh so the app can find it."""
    req = urllib.request.Request(f"https://ntfy.sh/{TOPIC}", data=url.encode(), method="POST",
                                 headers={"Title": "Chord Reader server address"})
    urllib.request.urlopen(req, timeout=20).read()


def _publisher():
    # ntfy keeps messages ~12 hours, so post again every 3 hours while the server runs
    while True:
        url = state["url"]
        if url:
            try:
                publish(url)
            except Exception as e:
                print("  (could not post the internet address to ntfy.sh:", e, ")")
                time.sleep(60)
                continue
        time.sleep(3 * 3600)


def _run_tunnel(port):
    while True:
        try:
            proc = subprocess.Popen(
                [CLOUDFLARED, "tunnel", "--no-autoupdate", "--url", f"http://localhost:{port}"],
                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, bufsize=1)
        except Exception as e:
            print("  Internet access is off: could not start cloudflared:", e)
            return
        state["proc"] = proc
        for line in proc.stdout:
            m = re.search(r"https://[a-z0-9-]+\.trycloudflare\.com", line)
            if m and m.group(0) != state["url"]:
                state["url"] = m.group(0)
                print("\n  Internet access is ON:", state["url"])
                print("  Connection code for the app (Settings > Use it away from home):  " + CODE + "\n")
                try:
                    publish(state["url"])
                except Exception as e:
                    print("  (could not post the address to ntfy.sh:", e, ")")
        proc.wait()
        state["url"] = None
        print("  cloudflared stopped - restarting it in 10 s")
        time.sleep(10)


def start(port=7860):
    if os.environ.get("CR_TUNNEL", "1") == "0":
        print("  Internet access is off (CR_TUNNEL=0).")
        return
    if not os.path.exists(CLOUDFLARED):
        print("  Internet access is off: cloudflared.exe is missing (start_server.bat downloads it).")
        return
    threading.Thread(target=_run_tunnel, args=(port,), daemon=True).start()
    threading.Thread(target=_publisher, daemon=True).start()


def stop():
    p = state.get("proc")
    if p and p.poll() is None:
        p.terminate()
