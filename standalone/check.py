"""Offline structural checks on the delivered bytes. Does not run ART or the hardware."""
from pathlib import Path
import tempfile,subprocess,sys,zipfile,hashlib,zlib,struct
from io import BytesIO
def read(b,i,size=4):return int.from_bytes(b[i:i+size],'little')
def unpack(b):
    i=0;res=[]
    while i<len(b):
        n=read(b,i);i+=4
        assert i+n<=len(b)
        res.append(b[i:i+n]);i+=n
    return res
def signature(apk,tmp):
    cd=read(apk,len(apk)-6)
    assert apk[cd:cd+4]==b'PK\x01\x02'
    assert apk[cd-16:cd]==b'APK Sig Block 42'
    n=read(apk,cd-24,8);pos=cd-n-8
    assert read(apk,pos,8)==n and read(apk,pos+8,8)==n-32
    assert read(apk,pos+16)==0x7109871a
    [signers]=unpack(apk[pos+20:cd-24]);[signer]=unpack(signers)
    signed,sigs,key=unpack(signer)
    hashes,certs,attrs=unpack(signed);[cert]=unpack(certs);[spec]=unpack(hashes);[sig]=unpack(sigs)
    assert read(spec,0)==read(sig,0)==259
    [proof]=unpack(sig[4:]);[expected]=unpack(spec[4:])
    chunks=[]
    for part in [apk[:pos],apk[cd:-22],apk[-22:-6]+pos.to_bytes(4,'little')+apk[-2:]]:
        while part:
            piece,part=part[:1<<20],part[1<<20:]
            chunks.append(hashlib.sha256(bytes([165])+len(piece).to_bytes(4,'little')+piece).digest())
    actual=hashlib.sha256(b'Z'+len(chunks).to_bytes(4,'little')+b''.join(chunks)).digest()
    assert actual==expected
    for name,data in [('signed.bin',signed),('key.der',key),('cert.der',cert),('signature.bin',proof)]:
        (tmp/name).write_bytes(data)
    subprocess.run(['java',str(Path(__file__).with_name('Signer.java')),str(tmp),'verify'],check=True)
    print('Content digest and v2 block verified')
def axml(b):
    assert read(b,0)==0x80003 and read(b,4)==len(b)
    i=8;stack=[];found=[];strings=[]
    while i<len(b):
        tag,header,size=struct.unpack_from('<HHI',b,i)
        assert header<=size and size%4==0 and size>0
        if tag==1:
            base=i+read(b,i+20)
            for j in range(read(b,i+8)):
                off=base+read(b,i+28+4*j)
                strings.append(b[off+2:off+2+2*read(b,off,2)].decode('utf-16-le'))
        elif tag==258:
            name=strings[read(b,i+20)]
            attrs={}
            for k in range(read(b,i+28,2)):
                ns,key,raw,kind,val=struct.unpack_from('<5I',b,i+36+20*k)
                attrs[strings[key]]=strings[val] if kind>>24==3 else val
            stack.append(name);found.append((name,attrs))
        elif tag==259:assert stack.pop()==strings[read(b,i+20)]
        i+=size
    assert not stack and i==len(b)
    assert [a['name'] for t,a in found if t=='uses-permission']==['android.permission.CAMERA','android.permission.RECORD_AUDIO']
    assert ('uses-sdk',{'minSdkVersion':31,'targetSdkVersion':34}) in found
    assert found[-1][1]['name']=='android.intent.category.LAUNCHER'
    print('Manifest checked',found[0][1])
def dex(b,tmp):
    assert b[:8]==b'dex\n035\0' and read(b,32)==len(b)
    assert zlib.adler32(b[12:])==read(b,8) and hashlib.sha1(b[32:]).digest()==b[12:32]
    def uleb(i):
        v=0;shift=0
        while True:
            x=b[i];v|=(x&127)<<shift;i+=1
            if x<128:return v,i
            shift+=7
    sn,so,tn,to,pn,po,fn,fo,mn,mo,cn,co=struct.unpack_from('<12I',b,56)
    def half(i):return read(b,i,2)
    strings=[]
    for k in range(sn):
        n,i=uleb(read(b,so+4*k))
        s=b[i:b.index(0,i)].decode('utf8','surrogatepass')
        assert len(s)==n
        strings.append(s)
    assert strings==sorted(set(strings))
    types=[strings[read(b,to+4*k)] for k in range(tn)]
    assert types==sorted(set(types))
    protos=[]
    for k in range(pn):
        sh,ret,a=struct.unpack_from('<3I',b,po+12*k)
        args=tuple(half(a+4+j*2) for j in range(read(b,a))) if a else ()
        protos.append((ret,args))
        assert strings[sh]==''.join('L' if types[i][0]=='[' else types[i][0] for i in [ret,*args])
    assert protos==sorted(set(protos))
    def table(base,count):return [(half(off),read(b,off+4),half(off+2)) for off in range(base,base+8*count,8)]
    fields=table(fo,fn);methods=table(mo,mn)
    assert fields==sorted(set(fields)) and methods==sorted(set(methods))
    assert cn==2
    mp=read(b,52)
    offsets=[read(b,mp+12+i*12) for i in range(read(b,mp))]
    assert offsets==sorted(set(offsets)) and offsets[-1]==mp
    count=0
    for k in range(cn):
        base=co+k*32;owner=read(b,base);ptr=read(b,base+24)
        nums=[]
        for _ in range(4):x,ptr=uleb(ptr);nums.append(x)
        for group,n in enumerate(nums):
            index=0
            for _ in range(n):
                diff,ptr=uleb(ptr);index+=diff;flags,ptr=uleb(ptr)
                if group<2:
                    assert fields[index][0]==owner
                    continue
                pos,ptr=uleb(ptr)
                assert pos%4==0 and methods[index][0]==owner
                registers,ins,outs,tries,debug,length=struct.unpack_from('<4H2I',b,pos)
                assert ins==1+len(protos[methods[index][2]][1])
                code=struct.unpack_from('<'+'H'*length,b,pos+16)
                i=0;starts=set();targets=[]
                while i<length:
                    starts.add(i);op=code[i]&255;high=code[i]>>8
                    if op in [10,12,13,14,15,33]:size=1
                    elif op in [19,26,34,35,41,51,53,56,57,68,70,77,84,91,98,216]:
                        size=2;val=code[i+1]
                        if op in [41,51,53,56,57]:targets.append(i+(val if val<32768 else val-65536))
                        if op==26:assert val<sn
                        if op in (34,35):assert val<tn
                        if op in (84,91,98):assert val<fn
                    elif 110<=op<=120:
                        size=3;method=methods[code[i+1]];args=protos[method[2]][1]
                        expected=len(args)+int(op not in (113,119))
                        actual=high if op>=116 else high>>4
                        assert actual==expected and actual<=outs
                        if op>=116:assert code[i+2]+actual<=registers
                    else:raise AssertionError((op,strings[methods[index][1]]))
                    i+=size
                assert i==length and set(targets)<=starts
                count+=1
    page=max(strings,key=len)
    assert 'window.StudioOutput' in page and 'smartCamera' in page
    script=page.split('<script>')[1].split('</script>')[0]
    js=tmp/'studio.js';js.write_bytes(script.encode('utf8','surrogatepass'))
    subprocess.run(['node','--check',str(js)],check=True)
    print('DEX tables, instructions, branches and embedded script checked.',count,'implemented methods')
if __name__=='__main__':
    apk=Path(sys.argv[1]).read_bytes()
    with tempfile.TemporaryDirectory() as name:
        tmp=Path(name)
        signature(apk,tmp)
        with zipfile.ZipFile(BytesIO(apk)) as archive:
            assert archive.testzip() is None and len(archive.namelist())==2
            axml(archive.read('AndroidManifest.xml'))
            dex(archive.read('classes.dex'),tmp)
    print('APK SHA-256',hashlib.sha256(apk).hexdigest())
