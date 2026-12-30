"""Drives libdj.so the way the Android host will: it owns sockets, files and time."""
import ctypes, socket, struct, threading, time, os
from server import R,u32,st
L=ctypes.CDLL(os.path.join(os.path.dirname(os.path.abspath(__file__)),'libdj.so'))
L.dj_new.restype=ctypes.c_uint64; L.dj_event.restype=ctypes.c_int64; L.dj_take.restype=ctypes.c_uint64
L.dj_event.argtypes=[ctypes.c_uint64,ctypes.c_char_p,ctypes.c_size_t]; L.dj_take.argtypes=[ctypes.c_uint64,ctypes.c_char_p,ctypes.c_size_t]
u64=lambda x: struct.pack('<Q',x)
class Host:
    def __init__(s,name,srv,reachable=True,files=None):
        s.h=L.dj_new(); assert s.h; s.name=name; s.srv=srv; s.lock=threading.RLock(); s.sk={}; s.ev=[]; s.raw={}; s.files=files or {}; s.down={}; s.nextin=1<<31; s.throttle=0; s.t0=time.time()
        s.l=socket.create_server(('127.0.0.1',0)); s.port=s.l.getsockname()[1]
        if reachable: threading.Thread(target=s.accept,daemon=True).start()
        else: s.l.close()
        threading.Thread(target=s.clock,daemon=True).start()
    def accept(s):
        while True:
            c,_=s.l.accept()
            with s.lock: i=s.nextin; s.nextin+=1; s.sk[i]=c; s.go(b'\6'+u32(i))
            threading.Thread(target=s.read,args=(i,c),daemon=True).start()
    def clock(s):
        while True: s.go(b'\7'+u64(int((time.time()-s.t0)*1000))); time.sleep(.2)
    def go(s,e):
        with s.lock:
            n=L.dj_event(s.h,e,len(e))
            if n==-2: raise RuntimeError('engine trapped')
            if n<=0: return n
            b=ctypes.create_string_buffer(n); m=L.dj_take(s.h,b,n); assert m==n; b=b.raw; p=0
            while p<n:
                k,=struct.unpack_from('<I',b,p); s.act(b[p+4],R(b[p+5:p+4+k])); p+=4+k
    def act(s,o,r):
        if o==1:
            c,h,p=r.u32(),r.st(),r.u32()
            if h=='server.slsknet.org': h,p='127.0.0.1',s.srv
            threading.Thread(target=s.dial,args=(c,h,p),daemon=True).start()
        elif o==2:
            c=r.u32()
            try: s.sk[c].sendall(r.b[4:])
            except (KeyError,OSError): pass
        elif o==3:
            c=s.sk.pop(r.u32(),None)
            if c:
                try: c.shutdown(2)
                except OSError: pass
                c.close()
        elif o==4:
            c,i,off,size=r.u32(),r.u32(),r.u64(),r.u64(); s.raw[c]=(i,off,size)
        elif o==5:
            c,i,u,p,off,size=r.u32(),r.u32(),r.st(),r.st(),r.u64(),r.u64()
            threading.Thread(target=s.upload,args=(c,i,p,off),daemon=True).start(); s.ev.append(('upload',u,p,off))
        elif o==6: s.ev.append(('in',))
        elif o==7: s.ev.append(('refused',r.st()))
        elif o==8: s.ev.append(('search',r.u32(),r.st(),r.u8()))
        elif o==9:
            t,u,n,k=r.u32(),r.st(),r.u32(),r.u32(); fs=[]
            for _ in range(k): fs.append(dict(raw=r.raw(),name=r.st(),label=r.st(),fmt=r.u8(),size=r.u64(),br=r.u32(),secs=r.u32(),free=r.u8(),q=r.u32(),speed=r.u32(),score=r.u64()))
            s.ev.append(('results',t,u,n,fs))
        elif o==10: i,k,w=r.u32(),r.u8(),r.st(); s.ev.append(('state',i,k,w))
        elif o==11: s.ev.append(('queue',r.u32(),r.u32()))
        elif o==12: s.ev.append(('msg',r.st(),r.st()))
        elif o==15: s.ev.append(('offline',r.st()))
        elif o==16: s.ev.append(('notice',r.st()))
    def dial(s,i,h,p):
        try: c=socket.create_connection((h,p),5)
        except OSError: s.go(b'\3'+u32(i)); return
        c.settimeout(None)
        with s.lock: s.sk[i]=c; s.go(b'\2'+u32(i))
        s.read(i,c)
    def read(s,i,c):
        try:
            while True:
                if i in s.raw:
                    d,off,size=s.raw[i]; f=s.down[d]; f.seek(off); at=off
                    while at<size:
                        b=c.recv(65536)
                        if not b: break
                        f.write(b); at+=len(b)
                        if s.throttle: time.sleep(s.throttle)
                    f.flush(); s.raw.pop(i,None); s.go(b'\x0c'+u32(d)+u64(at)); return
                b=c.recv(65536)
                if not b: break
                s.go(b'\4'+u32(i)+b)
        except OSError: pass
        s.raw.pop(i,None); s.go(b'\5'+u32(i))
    def upload(s,c,i,p,off):
        k=s.sk[c]
        with open(s.files[p],'rb') as f:
            f.seek(off)
            try:
                while (b:=f.read(65536)): k.sendall(b)
                k.shutdown(1); time.sleep(.2)
            except OSError: pass
        s.go(b'\x14'+u32(i))
    def login(s,pw='pw'): s.go(b'\1'+st(s.name)+st(pw)+u32(s.port)); return s
    def share(s): s.go(b'\x13'+u32(len(s.files))+b''.join(st(k)+u64(os.path.getsize(v))+u32(320)+u32(60) for k,v in s.files.items()))
    def get(s,i,user,t,path,off=0):
        s.down[i]=open(path,'r+b' if off else 'wb'); s.go(b'\x0a'+u32(i)+st(user)+st(t['raw'])+u64(t['size'])+u64(off))
    def wait(s,f,t=20):
        end=time.time()+t
        while time.time()<end:
            for e in list(s.ev):
                if f(e): return e
            time.sleep(.02)
        raise TimeoutError(f'{s.name}: {s.ev[-8:]}')
