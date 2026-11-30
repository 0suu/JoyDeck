"""Runs only against an Android emulator; never pushes to a physical device."""
import argparse, re, secrets, shlex, socket, struct, subprocess, sys, time
parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument("serial",nargs="?",default="emulator-5562")
parser.add_argument("--page-size",type=int,choices=(4096,16384),default=16384,
                    help="expected emulator kernel page size in bytes (defaults to 16384)")
args=parser.parse_args()
serial=args.serial
if not serial.startswith("emulator-") or not serial[9:].isdigit():
    sys.exit("Refusing a non-emulator serial.")
adb=["adb","-s",serial]
def cmd(*a): return subprocess.check_output(adb+list(a),text=True)
assert cmd("shell","getprop ro.kernel.qemu").strip()=="1"
page_size=int(cmd("shell","getconf PAGE_SIZE").strip())
if page_size!=args.page_size:
    sys.exit(f"Expected a {args.page_size}-byte kernel page size, found {page_size}.")
remote=cmd("shell","mktemp /data/local/tmp/joydeck-test.XXXXXXXX").strip()
helper=None; helper_pid=None; events=None; port=None
try:
    cmd("push","Builds/joydeck-mouse-arm64",remote); cmd("shell","chmod 700 "+remote)
    port=cmd("forward","tcp:0","tcp:37630").strip()
    token=secrets.token_hex(16)
    helper=subprocess.Popen(
        adb+["shell","-T","echo $$; exec "+shlex.quote(remote)+" "+token],
        stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True)
    pid=helper.stdout.readline().strip()
    if not re.fullmatch(r"[1-9][0-9]*",pid):
        raise RuntimeError("helper shell did not return its PID")
    helper_pid=pid
    line=helper.stdout.readline().strip()
    assert line=="JoyDeck: waiting for reusable app sessions on device loopback.",line
    def mouse_present():return "JoyDeck Relative Mouse" in cmd("shell","dumpsys input")
    with socket.create_connection(("127.0.0.1",int(port)),timeout=3) as s:
        s.sendall(b"0"*32)
        assert s.recv(1)==b"", "wrong token accepted"
    assert helper.poll() is None,"wrong token stopped listener before a valid client"
    assert not mouse_present(),"mouse created without valid token"
    with socket.create_connection(("127.0.0.1",int(port)),timeout=4) as s:
        s.sendall(token.encode());assert s.recv(1)==b"F","current helper did not confirm the mouse session"
        for i in range(12):
            s.sendall(b"\x00");assert s.recv(1)==b"A"
            if mouse_present():break
            time.sleep(.08)
        assert mouse_present(),"Android did not enumerate the HID mouse"
        listing=cmd("shell","getevent -p")
        previous=None; path=None
        for line in listing.splitlines():
            if line.startswith("add device "):previous=line.split()[-1]
            if "JoyDeck Relative Mouse" in line:path=previous;break
        assert path,"no evdev path"
        events=subprocess.Popen(adb+["shell","getevent -l "+path],stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True)
        time.sleep(.25)
        for x,y,b in [(22,-19,0),(0,0,1),(0,0,0),(0,0,2),(0,0,0)]:
            s.sendall(struct.pack(">BhhB",1,x,y,b));time.sleep(.045)
        s.sendall(b"\x03\x01");time.sleep(.06)
        s.sendall(b"\x03\xff");time.sleep(.06)
        time.sleep(.2)
        events.terminate()
        evidence=events.communicate(timeout=4)[0]
        assert "REL_X" in evidence and "00000016" in evidence,repr(evidence)
        assert "REL_Y" in evidence and "ffffffed" in evidence,repr(evidence)
        for event in ["BTN_(?:LEFT|MOUSE)","BTN_RIGHT"]:
            for state in ["DOWN","UP"]:
                assert re.search(event+r"\s+"+state,evidence),repr(evidence)
        assert re.search(r"REL_WHEEL\s+00000001",evidence),repr(evidence)
        assert re.search(r"REL_WHEEL\s+ffffffff",evidence),repr(evidence)
        print(evidence.strip())
        s.sendall(b"\x04");time.sleep(.15)
        s.sendall(b"\x05");time.sleep(.15)
        s.sendall(b"\x06")
        # The emulator checks that the system shortcuts preserve the mouse session.
        s.sendall(b"\x00");assert s.recv(1)==b"A"
    for i in range(12):
        if not mouse_present():break
        time.sleep(.1)
    assert not mouse_present(),"device not removed on disconnect"
    with socket.create_connection(("127.0.0.1",int(port)),timeout=4) as s:
        s.sendall(token.encode());assert s.recv(1)==b"F","helper did not accept a new session"
        s.sendall(b"\x00");assert s.recv(1)==b"A"
    print("PASS: bad token, HID enumeration, XY, L/R buttons, vertical wheel, destroy on disconnect, and reuse")
finally:
    if helper_pid and helper.poll() is None:
        subprocess.run(adb+["shell","kill","-TERM",helper_pid],capture_output=True)
    for p in (events,helper):
        if p and p.poll() is None:p.terminate()
    if port:subprocess.run(adb+["forward","--remove","tcp:"+port],capture_output=True)
    subprocess.run(adb+["shell","rm -f "+remote],capture_output=True)
