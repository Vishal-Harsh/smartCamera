from dex import U,H
PACKAGE='in.smartcamera.studio'
def manifest():
    attrs={'label':0x1010001,'name':0x1010003,'exported':0x1010010,'configChanges':0x101001f,
           'minSdkVersion':0x101020c,'versionCode':0x101021b,'versionName':0x101021c,
           'targetSdkVersion':0x1010270,'allowBackup':0x1010280,'required':0x101028e}
    pool=list(attrs);none=0xffffffff
    def add(s):
        if s not in pool:pool.append(s)
        return pool.index(s)
    def chunk(t,size,payload):return H(t,size)+U(8+len(payload))+payload
    def node(t,payload):return chunk(t,16,U(1,none)+payload)
    prefix=add('android');ns=add('http://schemas.android.com/apk/res/android')
    def tag(n,values,children=b''):
        a=b''
        for k,v in sorted(values.items(),key=lambda kv:attrs.get(kv[0],0)):
            if isinstance(v,str):raw=data=add(v);kind=3
            elif isinstance(v,bool):raw=none;data=none if v else 0;kind=18
            else:raw=none;data=v;kind=16
            a+=U(ns if k in attrs else none,add(k),raw,8|(kind<<24),data)
        name=U(none,add(n))
        return node(0x102,name+H(20,20,len(values),0,0,0)+a)+children+node(0x103,name)
    content=tag('uses-sdk',dict(minSdkVersion=31,targetSdkVersion=34))
    for p in ['CAMERA','RECORD_AUDIO']:
        content+=tag('uses-permission',{'name':'android.permission.'+p})
    for feature in ['camera','microphone']:
        content+=tag('uses-feature',dict(name='android.hardware.'+feature,required=False))
    launch=tag('intent-filter',{},tag('action',dict(name='android.intent.action.MAIN'))+
        tag('category',dict(name='android.intent.category.LAUNCHER')))
    activity=tag('activity',dict(name=PACKAGE+'.Main',exported=True,configChanges=0x4a0),launch)
    content+=tag('application',dict(label='smartCamera Studio',allowBackup=False),activity)
    body=node(0x100,U(prefix,ns))+tag('manifest',dict(package=PACKAGE,versionCode=1,versionName='0.3.1'),content)+node(0x101,U(prefix,ns))
    data=b'';offsets=b''
    for s in pool:
        offsets+=U(len(data));data+=H(len(s))+s.encode('utf-16-le')+H(0)
    data+=b'\0'*(-len(data)%4)
    strings=chunk(1,28,U(len(pool),0,0,28+len(offsets),0)+offsets+data)
    return chunk(3,8,strings+chunk(0x180,8,U(*attrs.values()))+body)
