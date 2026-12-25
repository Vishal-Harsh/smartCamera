"""Small assembler for the two platform-only Studio classes. No Android library dependencies."""
from struct import pack
import zlib,hashlib
def U(*n):return pack('<'+'I'*len(n),*n)
def H(*n):return pack('<'+'H'*len(n),*[x&65535 for x in n])
def leb(n):
    assert n>=0
    return bytes([n]) if n<128 else bytes([(n&127)|128])+leb(n>>7)
def mutf(text):
    raw=text.encode('utf-16-le')
    chars=[int.from_bytes(raw[i:i+2],'little') for i in range(0,len(raw),2)]
    data=bytearray(leb(len(chars)))
    for n in chars:
        if 0<n<128:data.append(n)
        elif n<2048:data.extend([192|(n>>6),128|(n&63)])
        else:data.extend([224|(n>>12),128|((n>>6)&63),128|(n&63)])
    return bytes(data)+b'\0'
def align(n):return (n+3)&~3
def short(t):return 'L' if t[0] in 'L[' else t
def shorty(sig):return ''.join(map(short,sig))
class Code:
    def __init__(self,d,owner,name,sig,regs=16):
        self.d=d;self.words=[];self.labels={};self.fix=[];self.outs=0;self.regs=regs
        self.key=d.method(owner,name,sig)
        self.ins=len(sig)
        self.this=regs-self.ins
        d.defs[self.key]=self
        self.handler=None
    def emit(self,*words):self.words.extend(words)
    def ref(self,group,key):
        self.fix.append((len(self.words),group,key))
        self.emit(0)
    def new(self,r,t):
        self.emit(0x22|r<<8);self.ref('t',self.d.type(t))
    def const(self,r,v):
        assert -32768<=v<=32767
        self.emit(0x13|r<<8,v)
    def string(self,r,s):
        self.emit(0x1a|r<<8);self.d.strings.add(s);self.ref('s',s)
    def field(self,op,a,b,key):
        self.emit(op|a<<8|b<<12);self.ref('f',key)
    def get(self,a,b,key):self.field(0x54,a,b,key)
    def put(self,a,b,key):self.field(0x5b,a,b,key)
    def label(self,s):
        assert s not in self.labels
        self.labels[s]=len(self.words)
    def branch(self,op,r,target):
        self.emit(op|r<<8);self.ref('j',target)
    def zero(self,r,target):self.branch(0x38,r,target)
    def nonzero(self,r,target):self.branch(0x39,r,target)
    def jump(self,target):self.branch(0x29,0,target)
    def ret(self,r=None):self.emit(0x0e if r is None else 0x0f|r<<8)
    def invoke(self,owner,name,sig,args,res=None,op=0x6e):
        key=self.d.method(owner,name,sig)
        n=len(args)
        assert n==len(sig)-(op==0x71),(key,args)
        assert all(0<=i<self.regs for i in args)
        self.outs=max(self.outs,n)
        if n>5:
            assert args==list(range(args[0],args[0]+n))
            self.emit(op+6|n<<8);self.ref('m',key);self.emit(args[0])
        else:
            a,b,c,d,e=args+[0]*(5-n)
            self.emit(op|n<<12|e<<8);self.ref('m',key);self.emit(a|b<<4|c<<8|d<<12)
        if res is not None:
            assert sig[0]!='V'
            self.emit((0x0c if short(sig[0])=='L' else 0x0a)|res<<8)
    def make(self,indices):
        for i,group,key in self.fix:
            if group=='j':
                val=self.labels[key]-i+1
                assert val!=0 and -32768<=val<=32767
            else:val=indices[group][key]
            self.words[i]=val
        n=len(self.words)
        data=H(self.regs,self.ins,self.outs,int(self.handler is not None))+U(0,n)+H(*self.words)
        if self.handler:
            start,end,catch=[self.labels[t] for t in self.handler]
            data+=b'\0\0'*(n%2)+U(start)+H(end-start,1)+b'\x01\x00'+leb(catch)
        return data
class Dex:
    def __init__(self):
        self.strings=set();self.types=set();self.protos=set();self.methods=set();self.fields=set();self.defs={};self.classes={}
    def type(self,t):self.types.add(t);self.strings.add(t);return t
    def cls(self,c,s):self.classes[self.type(c)]=self.type(s)
    def field(self,c,n,t):
        self.strings.add(n);key=(self.type(c),n,self.type(t));self.fields.add(key);return key
    def method(self,c,n,sig):
        sig=tuple(sig)
        for t in sig:self.type(t)
        self.protos.add(sig);self.strings.update((n,shorty(sig)))
        key=(self.type(c),n,sig);self.methods.add(key);return key
    def build(self):
        seq={k:sorted(v) for k,v in zip('stpfm',[self.strings,self.types,self.protos,self.fields,self.methods])}
        ix={k:{a:i for i,a in enumerate(v)} for k,v in seq.items()}
        S,T,P,F,M=[ix[k] for k in 'stpfm']
        classes=sorted(self.classes)
        pos=112;sections=[(0,1,0)];hdr=b''
        for i,(items,size) in enumerate(zip([S,T,P,F,M,classes],[4,4,12,8,8,32]),1):
            if items:sections.append((i,len(items),pos))
            hdr+=U(len(items),pos if items else 0);pos+=len(items)*size
        start=pos;data=bytearray()
        def off():return start+len(data)
        def pad():data.extend(b'\0'*(align(off())-off()))
        sections.append((0x2002,len(S),off()));ids=b''
        for s in S:ids+=U(off());data+=mutf(s)
        for t in T:ids+=U(S[t])
        pad()
        lists={};args=sorted(set(p[1:] for p in P if len(p)>1))
        if args:sections.append((0x1001,len(args),off()))
        for a in args:
            lists[a]=off();data+=U(len(a))+H(*[T[t] for t in a]);pad()
        for p in P:ids+=U(S[shorty(p)],T[p[0]],lists.get(p[1:],0))
        for c,n,t in F:ids+=H(T[c],T[t])+U(S[n])
        for c,n,p in M:ids+=H(T[c],P[p])+U(S[n])
        sections.append((0x2001,len(self.defs),off()))
        offsets={}
        for k in sorted(self.defs):
            offsets[k]=off();data+=self.defs[k].make(ix);pad()
        sections.append((0x2000,len(classes),off()))
        for c in classes:
            ids+=U(T[c],0x11,T[self.classes[c]],0,0xffffffff,0,off(),0)
            fs=[k for k in F if k[0]==c]
            direct=[k for k in offsets if k[0]==c and k[1]=='<init>']
            virtual=[k for k in offsets if k[0]==c and k[1]!='<init>']
            data+=b'\0'+leb(len(fs))+leb(len(direct))+leb(len(virtual))
            prev=0
            for key in fs:
                data+=leb(F[key]-prev)+leb(1);prev=F[key]
            for group in [direct,virtual]:
                prev=0
                for key in group:
                    data+=leb(M[key]-prev)+leb(0x10001 if group is direct else 1)+leb(offsets[key]);prev=M[key]
        assert len(ids)==start-112
        pad();mp=off();sections.append((0x1000,1,mp))
        data+=U(len(sections))
        for kind,count,ptr in sections:data+=U(kind,count,ptr)
        body=U(off(),112,0x12345678,0,0,mp)+hdr+U(len(data),start)+ids+data
        body=hashlib.sha1(body).digest()+body
        return b'dex\n035\0'+U(zlib.adler32(body))+body
