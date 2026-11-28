#!/usr/bin/env python3
"""
핑거 리모컨 – 컴퓨터(PC) 수신 프로그램
폰의 '핑거 리모컨' 앱으로 이 컴퓨터를 무선 마우스/터치패드처럼 조작합니다.

  - 폰 앱과 같은 프로토콜(TCP 47123, 줄 단위 텍스트, PIN 인증)
  - 같은 Wi-Fi/공유기에 있으면 폰에서 자동 검색 (mDNS, 서비스 _fingerremote._tcp)
  - 윈도우 / macOS / 리눅스(X11) 지원. 마우스·키보드 입력은 pynput 사용

실행:  python finger_pc.py          (창 표시)
       python finger_pc.py --nogui  (창 없이)
       python finger_pc.py --dry-run (실제로 마우스를 움직이지 않고 명령만 출력 – 테스트용)
"""
import base64
import json
import os
import platform
import queue
import random
import socket
import sys
import threading
import time

PORT = 47123
SERVICE_TYPE = "_fingerremote._tcp.local."
CONFIG_PATH = os.path.join(os.path.expanduser("~"), ".finger_remote_pc.json")
IS_WIN = platform.system() == "Windows"
IS_MAC = platform.system() == "Darwin"

events = queue.Queue()  # GUI에 보낼 상태 메시지


LAST = {"msg": ""}


def log(msg):
    try:
        print(msg, flush=True)
    except Exception:
        pass  # pythonw(창 없는 실행)에는 콘솔이 없음
    LAST["msg"] = msg
    events.put(msg)


# ---------------------------------------------------------------- 설정 / PIN
def load_config():
    try:
        with open(CONFIG_PATH, "r", encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return {}


def save_config(cfg):
    try:
        with open(CONFIG_PATH, "w", encoding="utf-8") as f:
            json.dump(cfg, f)
    except Exception as e:
        log(f"설정 저장 실패: {e}")


config = load_config()
if "pin" not in config:
    config["pin"] = str(random.randint(1000, 9999))
    save_config(config)


def new_pin():
    config["pin"] = str(random.randint(1000, 9999))
    save_config(config)
    return config["pin"]


# ---------------------------------------------------------------- 화면 크기
def enable_dpi_awareness():
    """윈도우 배율(125%, 150%)에서도 커서가 정확한 거리만큼 움직이도록"""
    if IS_WIN:
        try:
            import ctypes
            ctypes.windll.shcore.SetProcessDpiAwareness(2)
        except Exception:
            try:
                import ctypes
                ctypes.windll.user32.SetProcessDPIAware()
            except Exception:
                pass


def screen_size():
    if IS_WIN:
        try:
            import ctypes
            u = ctypes.windll.user32
            return u.GetSystemMetrics(0), u.GetSystemMetrics(1)
        except Exception:
            pass
    if IS_MAC:
        try:
            import Quartz  # pynput 설치 시 함께 설치됨
            d = Quartz.CGMainDisplayID()
            return Quartz.CGDisplayPixelsWide(d), Quartz.CGDisplayPixelsHigh(d)
        except Exception:
            pass
    else:
        try:
            from Xlib import display  # 리눅스: pynput 설치 시 함께 설치됨
            scr = display.Display().screen()
            return scr.width_in_pixels, scr.height_in_pixels
        except Exception:
            pass
    return 1920, 1080


# ---------------------------------------------------------------- 입력 장치
class DryRunInput:
    """테스트용: 실제 입력 대신 기록만"""
    def __init__(self):
        self.log = []
        self.pos = [960, 540]

    def move(self, dx, dy):
        self.pos[0] += dx; self.pos[1] += dy
        self.log.append(("move", dx, dy))

    def move_to(self, x, y):
        self.pos = [x, y]; self.log.append(("move_to", x, y))

    def click(self, button="left", count=1):
        self.log.append(("click", button, count))

    def press(self, button="left"):
        self.log.append(("press", button))

    def release(self, button="left"):
        self.log.append(("release", button))

    def scroll(self, dx, dy):
        self.log.append(("scroll", dx, dy))

    def key(self, name):
        self.log.append(("key", name))

    def hotkey(self, *names):
        self.log.append(("hotkey",) + names)

    def type(self, text):
        self.log.append(("type", text))

    def lock(self):
        self.log.append(("lock",))


class RealInput:
    def __init__(self):
        from pynput.mouse import Button, Controller as Mouse
        from pynput.keyboard import Key, Controller as Keyboard
        self.Button, self.Key = Button, Key
        self.m, self.k = Mouse(), Keyboard()

    def _btn(self, b):
        return {"left": self.Button.left, "right": self.Button.right, "middle": self.Button.middle}[b]

    def _key(self, name):
        K = self.Key
        table = {
            "up": K.up, "down": K.down, "left": K.left, "right": K.right,
            "space": K.space, "enter": K.enter, "backspace": K.backspace, "esc": K.esc,
            "tab": K.tab, "pageup": K.page_up, "pagedown": K.page_down, "home": K.home, "end": K.end,
            "alt": K.alt, "ctrl": K.ctrl, "shift": K.shift, "win": K.cmd, "cmd": K.cmd,
            "vol_up": K.media_volume_up, "vol_down": K.media_volume_down, "mute": K.media_volume_mute,
            "play": K.media_play_pause, "next_track": K.media_next, "prev_track": K.media_previous,
            "print_screen": getattr(K, "print_screen", K.f12), "f11": K.f11,
        }
        return table.get(name, name)  # 한 글자면 그대로

    def move(self, dx, dy):
        self.m.move(dx, dy)

    def move_to(self, x, y):
        self.m.position = (x, y)

    def click(self, button="left", count=1):
        self.m.click(self._btn(button), count)

    def press(self, button="left"):
        self.m.press(self._btn(button))

    def release(self, button="left"):
        self.m.release(self._btn(button))

    def scroll(self, dx, dy):
        self.m.scroll(dx, dy)

    def key(self, name):
        k = self._key(name)
        self.k.press(k); self.k.release(k)

    def hotkey(self, *names):
        keys = [self._key(n) for n in names]
        for k in keys:
            self.k.press(k)
        for k in reversed(keys):
            self.k.release(k)

    def type(self, text):
        self.k.type(text)

    def lock(self):
        if IS_WIN:
            import ctypes
            ctypes.windll.user32.LockWorkStation()  # Win+L은 프로그램이 보낼 수 없어서 API로 잠금
        elif IS_MAC:
            self.hotkey("ctrl", "cmd", "q")
        else:
            os.system("loginctl lock-session || xdg-screensaver lock")


# ---------------------------------------------------------------- 명령 실행
class Executor:
    """폰 앱이 보내는 명령을 마우스·키보드 동작으로 변환"""

    def __init__(self, inp, size):
        self.inp = inp
        self.w, self.h = size
        self.unit = min(self.w, self.h)
        self.cfg = {}
        self.scroll_acc = 0.0
        self.auto = False
        self.last_nav = 0.0
        self.lock = threading.Lock()

    def cfg_f(self, k, d):
        try:
            return float(self.cfg.get(k, d))
        except ValueError:
            return d

    def nav(self, forward):
        now = time.time()
        if now - self.last_nav < self.cfg_f("n_cool", 400) / 1000.0:
            return
        self.last_nav = now
        if self.cfg.get("n_profile", "video") == "webtoon":
            # 웹툰: 화면 높이의 w_len 만큼 휠 스크롤 (휠 한 칸 ≈ 100px 기준)
            notches = max(1, round(self.cfg_f("w_len", 0.7) * self.h / 100))
            self.inp.scroll(0, -notches if forward else notches)
        else:
            # 영상: 유튜브 쇼츠 / 인스타 웹 등은 ↓↑ 키로 다음/이전
            self.inp.key("down" if forward else "up")

    def auto_loop(self):
        while self.auto:
            speed = self.cfg_f("w_speed", 0.08)  # 화면/초
            # 휠 한 칸(~100px)을 내릴 간격
            interval = max(0.02, 100.0 / max(1.0, speed * self.h))
            self.inp.scroll(0, -1)
            time.sleep(interval)

    def run(self, line):
        t = line.split()
        if not t:
            return
        c = t[0]
        with self.lock:
            if c == "MOVE":
                self.inp.move(round(float(t[1]) * self.unit), round(float(t[2]) * self.unit))
            elif c == "CLICK":
                self.inp.click("left", 1)
            elif c == "DCLICK":
                self.inp.click("left", 2)
            elif c in ("RCLICK", "LCLICK"):
                self.inp.click("right", 1)       # PC에선 길게 누르기 = 우클릭
            elif c == "MCLICK":
                self.inp.click("middle", 1)
            elif c == "DRAG":                    # DRAG DOWN / DRAG UP (끌기)
                (self.inp.press if t[1] == "DOWN" else self.inp.release)("left")
            elif c == "SCROLL":
                # 두 손가락 쓸기 실시간 (노트북 터치패드와 같음):
                # 손가락을 위로(dy<0) = 페이지가 아래로 = 휠 아래(음수)
                k = self.cfg_f("pc_scroll", 1.0) * 12
                self.scroll_acc += float(t[2]) * k
                n = int(self.scroll_acc)
                if n:
                    self.inp.scroll(0, n)
                    self.scroll_acc -= n
            elif c == "CSWIPE":
                pass                              # PC는 SCROLL로 이미 처리 (패드용 명령)
            elif c == "CENTER":
                self.inp.move_to(self.w // 2, self.h // 2)
            elif c in ("TAP", "DTAP"):
                self.inp.move_to(round(float(t[1]) * self.w), round(float(t[2]) * self.h))
                self.inp.click("left", 2 if c == "DTAP" else 1)
            elif c == "LONG":
                self.inp.move_to(round(float(t[1]) * self.w), round(float(t[2]) * self.h))
                self.inp.click("right", 1)
            elif c == "SWIPE":
                # 터치 모드 스와이프 → 휠 스크롤 (세로 이동량 기준)
                pts = [tuple(map(float, p.split(","))) for p in t[2:]]
                if len(pts) >= 2:
                    dy = pts[-1][1] - pts[0][1]
                    notches = round(-dy * self.h / 100 * 1.5)
                    if notches:
                        self.inp.scroll(0, -notches)
            elif c == "NEXT":
                self.auto = False; self.nav(True)
            elif c == "PREV":
                self.auto = False; self.nav(False)
            elif c == "PAUSE":
                self.inp.key("space")
            elif c == "LIKE":
                self.inp.click("left", 2)
            elif c == "BACK":
                self.inp.hotkey("cmd", "[") if IS_MAC else self.inp.hotkey("alt", "left")
            elif c == "HOME":
                self.sys("HOME")
            elif c == "SYS":
                self.sys(t[1])
            elif c == "VOL":
                self.inp.key({"UP": "vol_up", "DOWN": "vol_down", "MUTE": "mute"}.get(t[1], "mute"))
            elif c == "KEY":
                self.inp.key(t[1].lower())
            elif c == "HOTKEY":
                self.inp.hotkey(*[x.lower() for x in t[1:]])
            elif c == "TEXT":
                self.inp.type(base64.b64decode(t[1]).decode("utf-8"))
            elif c == "WAUTO":
                if t[1] == "ON" and not self.auto:
                    self.auto = True
                    threading.Thread(target=self.auto_loop, daemon=True).start()
                elif t[1] == "OFF":
                    self.auto = False
            elif c == "CFG":
                self.cfg[t[1]] = t[2] if len(t) > 2 else ""
            elif c == "CURSOR":
                pass  # PC는 실제 마우스 커서를 쓰므로 표시할 것 없음

    def sys(self, what):
        if IS_MAC:
            m = {"HOME": ("f11",), "RECENTS": ("ctrl", "up"), "SHOT": ("cmd", "shift", "4")}
        else:
            m = {
                "HOME": ("win", "d"),          # 바탕화면 보기
                "RECENTS": ("win", "tab"),     # 작업 보기
                "NOTIF": ("win", "n"),         # 알림 센터 (윈도우 11)
                "QS": ("win", "a"),            # 빠른 설정
                "SHOT": ("win", "shift", "s"), # 캡처 도구
                "BACK": ("alt", "left"),
            }
        if what == "LOCK":
            self.inp.lock()
        elif what in m:
            self.inp.hotkey(*m[what])


# ---------------------------------------------------------------- 네트워크
def local_ips():
    ips = set()
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))  # 실제로 보내지 않음, 기본 경로의 내 IP만 확인
        ips.add(s.getsockname()[0])
        s.close()
    except Exception:
        pass
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            if not ip.startswith("127."):
                ips.add(ip)
    except Exception:
        pass
    return sorted(ips)


class Server:
    def __init__(self, executor, port=PORT):
        self.ex = executor
        self.port = port
        self.clients = 0
        self.zc = None
        self.fails = {}       # ip -> (연속 실패 횟수, 차단 해제 시각)

    def start(self):
        self.sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self.sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self.sock.bind(("0.0.0.0", self.port))
        self.sock.listen(4)
        threading.Thread(target=self.accept_loop, daemon=True).start()
        self.advertise()

    def advertise(self):
        try:
            from zeroconf import ServiceInfo, Zeroconf
            ips = local_ips()
            name = "FingerPad-PC " + socket.gethostname()
            info = ServiceInfo(
                SERVICE_TYPE, f"{name}.{SERVICE_TYPE}",
                addresses=[socket.inet_aton(ip) for ips_ in [ips] for ip in ips_],
                port=self.port, properties={"type": "pc"},
            )
            self.zc = Zeroconf()
            self.zc.register_service(info)
            log("폰 자동 검색 켜짐 (mDNS)")
        except Exception as e:
            log(f"자동 검색 사용 불가 ({e}) – 폰에서 IP를 직접 입력하세요")

    def accept_loop(self):
        while True:
            conn, addr = self.sock.accept()
            threading.Thread(target=self.handle, args=(conn, addr), daemon=True).start()

    def handle(self, conn, addr):
        who = addr[0]
        conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        conn.settimeout(90)
        f = conn.makefile("rwb", buffering=0)
        authed = False
        try:
            # PIN을 계속 틀리면 점점 오래 차단 (5번째부터 30초, 60초, 120초 …)
            count, until = self.fails.get(who, (0, 0))
            if time.time() < until:
                f.write(b"DENY\n")
                return
            hello = f.readline().decode("utf-8", "replace").split()
            if len(hello) < 2 or hello[0] != "HELLO" or hello[1] != config["pin"]:
                count += 1
                block = 30 * (2 ** (count - 5)) if count >= 5 else 0
                self.fails[who] = (count, time.time() + block)
                f.write(b"DENY\n")
                log(f"PIN 불일치로 거부: {who}" + (f" ({block}초 차단)" if block else ""))
                return
            self.fails.pop(who, None)
            f.write(("OK PC_" + socket.gethostname().replace(" ", "_") + " V8\n").encode())  # V = 기능 버전
            self.clients += 1
            authed = True
            log(f"🟢 폰 연결됨: {who}")
            for raw in f:
                line = raw.decode("utf-8", "replace").strip()
                if not line:
                    continue
                if line == "PING":
                    f.write(b"PONG\n")
                    continue
                try:
                    self.ex.run(line)
                except Exception as e:
                    log(f"명령 오류 '{line[:40]}': {e}")
        except Exception:
            pass
        finally:
            if authed:  # PIN이 맞았던 연결만 '연결된 폰 수'에서 뺌
                self.clients = max(0, self.clients - 1)
                log(f"연결 끊김: {who}")
            try:
                conn.close()
            except Exception:
                pass


# ---------------------------------------------------------------- 화면 (브라우저)
UI_PORT = 47124

PAGE = """<!doctype html><html lang="ko"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>핑거 리모컨 PC</title>
<style>
:root{--bg:#f4f4f8;--card:#fff;--text:#15151c;--sub:#6c6c78;--line:#e1e1ea;--accent:#ff3d6e;--ok:#159a5b}
@media (prefers-color-scheme:dark){:root{--bg:#0d0d12;--card:#17171e;--text:#f3f3f8;--sub:#9a9aa8;--line:#2a2a35;--ok:#3ddc84}}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);font-family:"Malgun Gothic","Apple SD Gothic Neo",system-ui,sans-serif}
main{max-width:460px;margin:48px auto;padding:0 20px}
.logo{width:64px;height:64px;border-radius:16px;background:var(--accent);display:grid;place-items:center;font-size:32px}
h1{font-size:28px;margin:16px 0 4px}.sub{color:var(--sub);margin:0 0 24px;line-height:1.6}
.card{background:var(--card);border:1px solid var(--line);border-radius:20px;padding:22px;margin-bottom:14px}
.label{color:var(--sub);font-size:13px;font-weight:700}
.pin{font-size:56px;font-weight:800;letter-spacing:.25em;color:var(--accent);margin:6px 0 2px;font-variant-numeric:tabular-nums}
.addr{font-family:Consolas,monospace;font-size:15px;word-break:break-all}
.status{display:flex;align-items:center;gap:10px;font-size:16px;font-weight:700}
.dot{width:12px;height:12px;border-radius:50%;background:#e5a50a}.dot.on{background:var(--ok)}
.ev{color:var(--sub);font-size:13px;margin-top:6px}
ol{margin:8px 0 0;padding-left:20px;line-height:1.9;color:var(--sub)}
.row{display:flex;gap:10px}button{flex:1;border:1px solid var(--line);background:var(--card);color:var(--text);
border-radius:14px;padding:13px;font-size:15px;cursor:pointer;font-family:inherit}button:hover{border-color:var(--accent)}
</style></head><body><main>
<div class="logo">👆</div><h1>핑거 리모컨 PC</h1>
<p class="sub">폰의 핑거 리모컨 앱으로 이 컴퓨터를 마우스처럼 조작합니다.<br>이 창은 닫아도 됩니다. 프로그램은 계속 실행돼요.</p>
<div class="card"><div class="label">PIN</div><div class="pin" id="pin">----</div>
<div class="label" style="margin-top:12px">이 컴퓨터 주소</div><div class="addr" id="addr"></div></div>
<div class="card"><div class="status"><span class="dot" id="dot"></span><span id="st">확인 중…</span></div><div class="ev" id="ev"></div></div>
<div class="card"><div class="label">폰에서 연결하는 법</div>
<ol><li>폰: 핑거 리모컨 → <b>리모컨으로 쓰기</b></li><li>목록에서 <b>PC</b> 선택 (안 보이면 위 주소 입력)</li><li>위의 <b>PIN</b> 입력 → 연결</li></ol></div>
<div class="row"><button onclick="act('newpin')">PIN 새로 만들기</button><button onclick="if(confirm('핑거 리모컨 PC를 끌까요?'))act('quit')">프로그램 끄기</button></div>
</main><script>
async function load(){try{const r=await fetch('/status');const j=await r.json();
pin.textContent=j.pin;addr.textContent=j.addrs.join('  /  ')||'네트워크 없음';
dot.className='dot'+(j.clients?' on':'');st.textContent=j.clients?'폰 연결됨':'폰 연결 대기 중';ev.textContent=j.event}
catch(e){st.textContent='프로그램이 꺼져 있습니다';dot.className='dot'}}
async function act(a){await fetch('/'+a,{method:'POST'});if(a==='quit'){document.body.innerHTML='<main><h1>종료했습니다</h1><p class=sub>다시 켜려면 바탕화면의 핑거 리모컨 PC 아이콘을 누르세요.</p></main>'}else load()}
load();setInterval(load,1000);
</script></body></html>"""


def start_ui(server):
    """127.0.0.1(이 컴퓨터 안에서만) 상태 페이지. 다른 기기에서는 접근 불가"""
    from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

    class H(BaseHTTPRequestHandler):
        def log_message(self, *a):
            pass

        def _send(self, code, body, ctype):
            b = body.encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(b)))
            self.end_headers()
            self.wfile.write(b)

        def do_GET(self):
            if self.path == "/status":
                self._send(200, json.dumps({
                    "pin": config["pin"], "port": server.port, "clients": server.clients,
                    "addrs": [f"{ip}:{server.port}" for ip in local_ips()], "event": LAST["msg"],
                }), "application/json")
            else:
                self._send(200, PAGE, "text/html; charset=utf-8")

        def do_POST(self):
            # 다른 웹사이트가 몰래 요청하지 못하게: 이 페이지에서 온 요청만 허용
            origin = self.headers.get("Origin", "")
            if origin and origin != f"http://127.0.0.1:{UI_PORT}":
                return self._send(403, "forbidden", "text/plain")
            if self.path == "/newpin":
                new_pin()
                log("PIN을 새로 만들었습니다")
                self._send(200, "ok", "text/plain")
            elif self.path == "/quit":
                self._send(200, "bye", "text/plain")
                threading.Timer(0.3, lambda: os._exit(0)).start()
            else:
                self._send(404, "no", "text/plain")

    httpd = ThreadingHTTPServer(("127.0.0.1", UI_PORT), H)
    threading.Thread(target=httpd.serve_forever, daemon=True).start()


def open_ui():
    import webbrowser
    try:
        webbrowser.open(f"http://127.0.0.1:{UI_PORT}/")
    except Exception:
        pass


def already_running():
    """이미 실행 중이면 새로 띄우지 않고 상태 창만 다시 엶"""
    try:
        socket.create_connection(("127.0.0.1", UI_PORT), timeout=0.5).close()
        return True
    except OSError:
        return False

def main():
    dry = "--dry-run" in sys.argv
    nogui = "--nogui" in sys.argv or dry
    if not nogui and already_running():
        open_ui()
        return
    enable_dpi_awareness()
    size = screen_size()
    inp = DryRunInput() if dry else RealInput()
    if dry:
        orig_run = Executor.run
        def run_and_print(self, line):
            n = len(self.inp.log)
            orig_run(self, line)
            for a in self.inp.log[n:]:
                print("ACTION", a, flush=True)
        Executor.run = run_and_print
    port = PORT
    for a in sys.argv:
        if a.startswith("--port="):
            port = int(a.split("=")[1])
    server = Server(Executor(inp, size), port)
    server.start()
    log(f"PIN {config['pin']}  주소 {', '.join(local_ips())}:{port}  화면 {size[0]}x{size[1]}")
    if not nogui:
        start_ui(server)
        open_ui()
    while True:
        time.sleep(3600)


if __name__ == "__main__":
    main()
