import base64, os, socket, struct, sys, threading
CNXN,AUTH,OPEN,OKAY,WRTE,CLSE=0x4e584e43,0x48545541,0x4e45504f,0x59414b4f,0x45545257,0x45534c43
enabled={'com.tcl.bi','com.tcl.guard','com.tcl.overseasappshow','com.tcl.tv','com.google.android.videos','com.tcl.messagebox'}
disabled={'com.tcl.keyhelp'}          # already off before the app ran
STUBBORN='com.tcl.messagebox'         # pm refuses this one
def send(c,cmd,a,b,d=b''): c.sendall(struct.pack('<6I',cmd,a,b,len(d),sum(d),cmd^0xffffffff)+d)
def exact(c,n):
    out=b''
    while len(out)<n:
        x=c.recv(n-len(out))
        if not x: raise EOFError
        out+=x
    return out
def read(c):
    cmd,a,b,n,s,m=struct.unpack('<6I',exact(c,24)); d=exact(c,n)
    assert m==cmd^0xffffffff and s==sum(d), 'bad header'
    return cmd,a,b,d
def run(line):
    p=line.split()
    if p[:3]==['pm','list','packages']:
        return ''.join('package:%s\n'%x for x in sorted(enabled if p[3]=='-e' else disabled))
    assert p[2:4]==['--user','0']; name=p[4]
    print('CMD',line,flush=True)
    if p[1]=='disable-user' and name!=STUBBORN: enabled.discard(name); disabled.add(name)
    if p[1]=='enable': disabled.discard(name); enabled.add(name)
    return ''
def serve(c):
    cmd,a,b,d=read(c); assert cmd==CNXN
    token=os.urandom(20); send(c,AUTH,1,0,token)
    cmd,a,b,sig=read(c); assert cmd==AUTH and a==2
    send(c,AUTH,1,0,token)
    cmd,a,b,pub=read(c); assert cmd==AUTH and a==3 and pub.endswith(b'\0')
    raw=base64.b64decode(pub.split()[0]); assert len(raw)==524
    words,n0inv=struct.unpack('<2I',raw[:8]); n=int.from_bytes(raw[8:264],'little')
    rr=int.from_bytes(raw[264:520],'little'); e=struct.unpack('<I',raw[520:])[0]
    assert words==64 and (n*n0inv+1)%2**32==0 and rr==pow(2,4096,n)
    em=pow(int.from_bytes(sig,'big'),e,n).to_bytes(256,'big')
    assert em==b'\0\1'+b'\xff'*218+b'\0'+bytes.fromhex('3021300906052b0e03021a05000414')+token, 'signature'
    print('AUTH OK',flush=True); send(c,CNXN,0x01000000,4096,b'device::\0')
    while True:
        cmd,local,b,d=read(c)
        if cmd!=OPEN: continue
        out=run(d.rstrip(b'\0').decode()[6:]).encode(); send(c,OKAY,99,local)
        for i in range(0,len(out),40):   # split into several packets
            send(c,WRTE,99,local,out[i:i+40]); assert read(c)[0]==OKAY
        send(c,CLSE,99,local); assert read(c)[0]==CLSE
s=socket.socket(); s.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1); s.bind(('127.0.0.1',15555)); s.listen()
while True:
    c,_=s.accept()
    try: serve(c)
    except EOFError: pass
