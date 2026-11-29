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


def ask_groq_key(force=False):
    """Ask once for the free Groq key (online lyrics AI). Kept in config.json, never in the app/repo."""
    cfg = load_config()
    if not force and (cfg.get("groq_key") or cfg.get("groq_asked")):
        return
    print()
    print("  ---- Lyrics AI (online, free) ----")
    print("  1. Open https://console.groq.com in a browser and sign in (free, no card).")
    print("  2. Click 'API Keys' > 'Create API Key', copy it (it starts with gsk_).")
    print("  3. Paste it here and press Enter.  (Just press Enter to skip;")
    print("     you can add it later with set_groq_key.bat.)")
    try:
        key = input("  Groq key: ").strip().strip('"')
    except EOFError:
        key = ""
    if key:
        cfg["groq_key"] = key
        print("  [OK] Key saved in server\\config.json - 'AI listens to the singing' now works.")
    else:
        print("  Skipped. The lyrics database still works.")
    cfg["groq_asked"] = True
    with open(CONFIG, "w") as f:
        json.dump(cfg, f, indent=2)
    print()


def came_through_tunnel(headers):
    """Cloudflare adds Cf-Connecting-Ip to every request it forwards."""
    return "cf-connecting-ip" in headers or "cf-ray" in headers


def _norm(c):
    return re.sub(r"[^a-z0-9]", "", (c or "").lower())


def code_ok(headers):
    # ignore case, spaces and dashes so "ABCD EFGH JKMN" also works
    return secrets.compare_digest(_norm(headers.get("x-access-code", "")), _norm(CODE))


def _ssl_context():
    # Python on Windows can carry an out-of-date certificate list ("certificate has expired").
    # certifi ships a fresh one (it comes with requests).
    import ssl
    try:
        import certifi
        return ssl.create_default_context(cafile=certifi.where())
    except Exception:
        return ssl.create_default_context()


def publish(url):
    """Post the tunnel address to ntfy.sh so the app can find it."""
    req = urllib.request.Request(f"https://ntfy.sh/{TOPIC}", data=url.encode(), method="POST",
                                 headers={"Title": "Chord Reader server address"})
    try:
        urllib.request.urlopen(req, timeout=20, context=_ssl_context()).read()
    except Exception as first:
        # backup: Windows' own curl.exe uses the Windows certificate store
        try:
            r = subprocess.run(["curl.exe" if os.name == "nt" else "curl", "-s", "-f", "-m", "20",
                                "-H", "Title: Chord Reader server address", "-d", url,
                                f"https://ntfy.sh/{TOPIC}"], capture_output=True, timeout=30)
            if r.returncode != 0:
                raise RuntimeError(f"curl exit {r.returncode}")
        except Exception as second:
            raise RuntimeError(f"{first} / backup: {second}")


def self_test(url, tries=12):
    """Call our own /health through the tunnel, like the phone does. Prints the result."""
    last = ""
    for _ in range(tries):
        time.sleep(5)               # new trycloudflare names take a few seconds to work
        try:
            req = urllib.request.Request(url + "/health", headers={"X-Access-Code": CODE,
                                                                   "User-Agent": "ChordReader-selftest"})
            body = urllib.request.urlopen(req, timeout=20, context=_ssl_context()).read().decode()
            if '"ok"' in body:
                print("  [OK] Internet test passed - phones on mobile data can connect now.")
                return True
            last = body[:120]
        except Exception as e:
            last = str(e)
    print("  [!!] Internet test FAILED:", last)
    print("       Phones on mobile data can't connect yet. Restart this window; if it keeps failing,")
    print("       send a photo of this window to Claude.")
    return False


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
                [CLOUDFLARED, "tunnel", "--no-autoupdate", "--url", f"http://127.0.0.1:{port}"],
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
                    print("  [OK] Address sent to ntfy.sh - the app can find it.")
                except Exception as e:
                    print("  [!!] Could not send the address to ntfy.sh:", e)
                threading.Thread(target=self_test, args=(state["url"],), daemon=True).start()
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
