import subprocess, os, sys, time, hashlib, shutil, struct
from server import Server,u32,st; from host import Host
os.chdir(os.path.dirname(os.path.abspath(__file__))); shutil.rmtree('out',1); os.mkdir('out'); shutil.rmtree('nic',1); os.mkdir('nic')
sha=lambda p:hashlib.sha256(open(p,'rb').read()).hexdigest()
S=Server(); D=os.path.abspath('share')
import socket; q=socket.socket(); q.bind(('127.0.0.1',0)); np=q.getsockname()[1]; q.close()
open('nic/config','w').write(f"""[server]
server = ('127.0.0.1', {S.port})
login = seller
passw = pw
portrange = ({np}, {np})
upnp = False
[transfers]
shared = [('Music', {D!r})]
rescanonstartup = True
""")
N=subprocess.Popen(['v/bin/nicotine','-n','-b','127.0.0.1','-c','nic/config','-u','nic/data'],stdout=open('nic/log','w'),stderr=subprocess.STDOUT)
ok=lambda n:print('PASS',n,flush=True)
try:
    for _ in range(100):
        if 'seller' in S.users: break
        time.sleep(.2)
    time.sleep(3)
    b=Host('nobody',S.port).login('bad'); assert 'Wrong password' in b.wait(lambda e:e[0]=='refused')[1]; ok('wrong password is reported')
    for reach in (True,False):
        tag='reachable' if reach else 'behind NAT'
        h=Host('dj_'+str(int(reach)),S.port,reach).login(); h.wait(lambda e:e[0]=='in')
        h.go(b'\x08'+st('test artist')); r=h.wait(lambda e:e[0]=='results' and e[2]=='seller'); fs=r[4]
        names=sorted(f['name'] for f in fs)
        assert names==['Test Artist - Four.aif','Test Artist - One.mp3','Test Artist - Three.aiff','Test Artist - Two.flac'],names
        ok(f'{tag}: {r[3]} files offered, 4 shown'); 
        if reach: print('    ',[(f['name'],f['label'],f['size']) for f in fs])
        for i,f in enumerate(fs,1):
            h.get(i,'seller',f,f'out/{int(reach)}_{f["name"]}'); h.wait(lambda e:e[0]=='state' and e[1]==i and e[2] in(3,4))
            assert sha(f'out/{int(reach)}_{f["name"]}')==sha(f'share/Afro/{f["name"]}'),h.ev[-5:]
        ok(f'{tag}: MP3, FLAC, AIFF and AIF downloaded, SHA-256 identical')
    # pause and resume
    f=[x for x in fs if x['fmt']==2][0]; h.throttle=.02; p='out/resume.aiff'; h.get(50,'seller',f,p); h.wait(lambda e:e[0]=='state' and e[1]==50 and e[2]==2); time.sleep(.5)
    h.go(b'\x0b'+u32(50)); time.sleep(.5); h.down[50].close(); part=os.path.getsize(p); assert 0<part<f['size'],part
    h.throttle=0; h.get(51,'seller',f,p,part); h.wait(lambda e:e[0]=='state' and e[1]==51 and e[2]==3); assert sha(p)==sha('share/Afro/'+f['name']); ok(f'paused at {part*100//f["size"]}%, resumed, SHA-256 identical')
    # sharing: one Blood client serving another
    a=Host('sharer',S.port,files={'DJ\\Set\\Shared Tune.mp3':'share/Afro/Test Artist - One.mp3'}).login(); a.wait(lambda e:e[0]=='in'); a.share()
    h.go(b'\x08'+st('shared tune')); r=h.wait(lambda e:e[0]=='results' and e[2]=='sharer'); assert r[4][0]['label']=='MP3 · 320 kbps · High Quality'
    h.get(60,'sharer',r[4][0],'out/up.mp3'); h.wait(lambda e:e[0]=='state' and e[1]==60 and e[2]==3); assert sha('out/up.mp3')==sha('share/Afro/Test Artist - One.mp3'); ok('upload from a chosen share works')
    x=dict(r[4][0]); x['raw']=b'DJ\\..\\secret.mp3'; h.get(61,'sharer',x,'out/x'); e=h.wait(lambda e:e[0]=='state' and e[1]==61 and e[2]==4); assert 'no longer shares' in e[3]; ok('unshared path refused: '+e[3])
    h.go(b'\x0d'+st('sharer')+st('hello')); assert a.wait(lambda e:e[0]=='msg')[1:]==('dj_0','hello'); time.sleep(.2); assert ('sharer',23,7) in S.log; ok('private chat delivered and acknowledged')
    h.go(b'\x11'+st('test artist two')); h.wait(lambda e:e[0]=='search' and e[3]==1); h.wait(lambda e:e[0]=='results' and len(e[4])==1); ok('wishlist search runs by itself')
    x=dict(fs[0]); h.get(70,'ghost',x,'out/g'); e=h.wait(lambda e:e[0]=='state' and e[1]==70 and e[2]==4); ok('offline source: '+e[3])
    if os.path.isdir('classes'):
        r=subprocess.run(['java','-Djava.library.path=.','-cp','classes','ClientTest',str(S.port)],timeout=120); assert r.returncode==0
    # source dies mid-transfer, then retry
    h.go(b'\x08'+st('big room')); f=h.wait(lambda e:e[0]=='results' and e[4] and 'Big' in e[4][0]['name'])[4][0]
    h.throttle=.02; h.get(80,'seller',f,'out/die'); h.wait(lambda e:e[0]=='state' and e[1]==80 and e[2]==2); time.sleep(.3); N.kill(); e=h.wait(lambda e:e[0]=='state' and e[1]==80 and e[2]==4); ok('source killed mid-transfer: '+e[3])
    n=0
    for _ in range(30): h.go(b'\x08'+st('zzz'))
    assert any(e[0]=='notice' for e in h.ev); ok('search flooding is held back')
    print('versions seen by server',S.versions)
finally: N.kill()
