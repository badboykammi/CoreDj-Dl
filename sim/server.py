"""A minimal Soulseek server: login, addresses, connection requests, searches and chat."""
import socket, struct, threading
u32=lambda x: struct.pack('<I',x)
st=lambda s:(lambda b:u32(len(b))+b)(s if isinstance(s,bytes) else s.encode())
def frame(c,b): return u32(len(b)+4)+u32(c)+b
class R:
    def __init__(s,b): s.b=b; s.p=0
    def u32(s): v,=struct.unpack_from('<I',s.b,s.p); s.p+=4; return v
    def u64(s): v,=struct.unpack_from('<Q',s.b,s.p); s.p+=8; return v
    def u8(s): s.p+=1; return s.b[s.p-1]
    def raw(s): n=s.u32(); s.p+=n; return s.b[s.p-n:s.p]
    def st(s): return s.raw().decode()
def rx(sk,n):
    b=b''
    while len(b)<n:
        d=sk.recv(n-len(b))
        if not d: raise EOFError
        b+=d
    return b
class Server:
    def __init__(s,port=0):
        s.l=socket.create_server(('127.0.0.1',port)); s.port=s.l.getsockname()[1]; s.users={}; s.ports={}; s.log=[]; s.versions={}; s.rooms={}
        threading.Thread(target=s.run,daemon=True).start()
    def run(s):
        while True:
            c,_=s.l.accept(); threading.Thread(target=s.one,args=(c,),daemon=True).start()
    def to(s,u,c,b):
        if u in s.users:
            try: s.users[u].sendall(frame(c,b))
            except OSError: pass
    def one(s,c):
        me=None
        try:
            while True:
                n,=struct.unpack('<I',rx(c,4)); b=rx(c,n); r=R(b); k=r.u32()
                if k==1:
                    u,p=r.st(),r.st(); s.versions[u]=r.u32()
                    if p=='bad': c.sendall(frame(1,b'\0'+st('INVALIDPASS'))); continue
                    me=u; s.users[u]=c
                    c.sendall(frame(1,b'\1'+st('hi')+u32(0x7f000001)+st('0'*32)+b'\0')); c.sendall(frame(104,u32(2))); c.sendall(frame(64,u32(1)+st('djs')+u32(1)+u32(3)))
                elif k==2: s.ports[me]=r.u32()
                elif k==3:
                    u=r.st(); on=u in s.users
                    c.sendall(frame(3,st(u)+u32(0x7f000001 if on else 0)+u32(s.ports.get(u,0) if on else 0)+u32(0)+b'\0\0'))
                elif k==5:
                    u=r.st(); c.sendall(frame(5,st(u)+b'\1'+u32(2)+u32(0)*4+u32(0)+st('')))
                elif k==18:
                    t,u,ty=r.u32(),r.st(),r.st()
                    s.to(u,18,st(me)+st(ty)+u32(0x7f000001)+u32(s.ports.get(me,0))+u32(t)+b'\0'+u32(0)+u32(0))
                elif k==1001: t,u=r.u32(),r.st(); s.to(u,1001,u32(t))
                elif k in(26,103):
                    t,q=r.u32(),r.st(); s.log.append((me,k,q))
                    for u in list(s.users):
                        if u!=me: s.to(u,26,st(me)+u32(t)+st(q))
                elif k==22: u,m=r.st(),r.st(); s.to(u,22,u32(7)+u32(1)+st(me)+st(m)+b'\1')
                elif k==14: s.rooms.setdefault(r.st(),set()).add(me)
                elif k==13:
                    m,t=r.st(),r.st()
                    for u in s.rooms.get(m,()): s.to(u,13,st(m)+st(me)+st(t))
                elif k==23: s.log.append((me,23,r.u32()))
                elif k==35: s.log.append((me,35,(r.u32(),r.u32())))
        except (EOFError,OSError): pass
        if me and s.users.get(me) is c: del s.users[me]
