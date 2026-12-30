import random, struct, zlib, time
from host import L,Host; from server import u32,st,frame
import ctypes
L.dj_free.argtypes=[ctypes.c_uint64]; L.blood_last_trap_msg.restype=ctypes.c_char_p; random.seed(7); u64=lambda x:struct.pack('<Q',x)
acts=0; dead=False; fresh_n=0
def ev(h,b):
    n=L.dj_event(h,b,len(b)); assert n!=-2,('trap',b[:80])
    if n==0 and L.blood_last_trap_code(): print('TRAP',L.blood_last_trap_msg(),b[:120],len(b)); raise SystemExit(1)
    if n>0:
        global acts,dead; acts+=1
        o=ctypes.create_string_buffer(n); L.dj_take(h,o,n); p=0
        while p<n:
            k,=struct.unpack_from('<I',o.raw,p); dead|=o.raw[p+4]==3; p+=4+k
def fresh():
    h=L.dj_new(); ev(h,b'\1'+st('me')+st('pw')+u32(1)); ev(h,b'\2'+u32(0)); ev(h,b'\4'+u32(0)+frame(1,b'\1'+st('')+u32(1)+st('')+b'\0'))
    ev(h,b'\x13'+u32(1)+st('A\\b c.mp3')+u64(9)+u32(320)+u32(5)); ev(h,b'\x08'+st('q')); ev(h,b'\x0a'+u32(1)+st('p')+st('x.mp3')+u64(100)+u64(0))
    ev(h,b'\6'+u32(1<<31)); ev(h,b'\4'+u32(1<<31)+u32(1+4+1+4+1+4)+b'\1'+st('p')+st('P')+u32(0)); return h
one=b'\1'+st('a\\x.mp3')+u64(5)+st('')+u32(1)+u32(0)+u32(320)
rep=st('p')+u32(4)+u32(1)+one+b'\1'+u32(1)+u32(0)
good=[(1<<31,9,zlib.compress(rep)),(1<<31,40,u32(1)+u32(5)+st('x.mp3')+u64(100)),(1<<31,43,st('A\\b c.mp3')),(1<<31,51,st('A\\b c.mp3')),(1<<31,41,u32(5)+b'\1'),(1<<31,50,st('x.mp3')+st('no')),(1<<31,44,st('x.mp3')+u32(3)),(1<<31,4,b''),(1<<31,15,b''),
 (0,3,st('p')+u32(0x7f000001)+u32(80)),(0,18,st('z')+st('F')+u32(9)+u32(9)+u32(9)),(0,26,st('z')+u32(1)+st('b c')),(0,64,u32(2)+st('a')+st('b')+u32(2)+u32(1)+u32(5)),(0,69,u32(1)+st('p')),(0,102,u32(1)+st('p')+u32(5)+u32(5)),(0,104,u32(1)),(0,160,u32(1)+st('bad')),(0,1001,u32(2)),(0,22,u32(1)+u32(1)+st('a')+st('b')+b'\1'),(0,93,b'\3'+u32(49)+st('a')+u32(1)+st('b'))]
h=fresh(); n=0; end=time.time()+40
while time.time()<end:
    c,k,b=random.choice(good); b=bytearray(b)
    inner=k==9 and random.random()<.7
    if inner: b=bytearray(rep)
    for _ in range(random.randint(0,4)):
        if b:
            i=random.randrange(len(b)); r=random.random()
            if r<.5: b[i]=random.choice([0,1,127,255,random.randrange(256)])
            elif r<.8: del b[i:]
            else: b[i:i+4]=b'\xff\xff\xff\xff'
    if inner: b=zlib.compress(bytes(b))
    f=frame(k,bytes(b))
    if random.random()<.03: f=bytes(random.randrange(256) for _ in range(40))
    ev(h,b'\4'+u32(c)+f); n+=1
    if random.random()<.1: ev(h,b'\7'+u64(random.randrange(10**7)))
    if dead or n%200==0: L.dj_free(h); h=fresh(); dead=False; fresh_n+=1
print('PASS fuzz:',n,'corrupted messages, no crash;',acts,'produced a response;',fresh_n,'engine restarts')
