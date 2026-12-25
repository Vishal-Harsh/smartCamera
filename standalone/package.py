"""Create a separate debug APK from Studio, using local Python and JDK tools."""
from pathlib import Path
import os,sys,hashlib,subprocess,secrets,io,zipfile,struct
from dex import U
from shell import build
from manifest import manifest
root=Path(__file__).resolve().parent
project=root.parent
magic=b'APK Sig Block 42'
algorithm=0x0103
def q(n):return struct.pack('<Q',n)
def lp(data):return U(len(data))+data
def digest(parts):
    chunks=[hashlib.sha256(b'\xa5'+lp(p[i:i+1048576])).digest() for p in parts for i in range(0,len(p),1048576)]
    return hashlib.sha256(b'\x5a'+U(len(chunks))+b''.join(chunks)).digest()
def signed(parts,private):
    private.mkdir(parents=True,exist_ok=True)
    password=private/'debug.pass'
    if not password.exists():password.write_text(secrets.token_urlsafe(32),encoding='ascii')
    env=dict(os.environ,STUDIO_STORE_PASSWORD=password.read_text(encoding='ascii'))
    if not (private/'studio.p12').exists():
        subprocess.run(['keytool','-genkeypair','-alias','studio','-keyalg','RSA','-keysize','3072',
            '-validity','3650','-keystore',str(private/'studio.p12'),'-storetype','PKCS12',
            '-storepass:env','STUDIO_STORE_PASSWORD','-dname','CN=smartCamera Studio Development'],env=env,check=True)
    def sign(data):
        (private/'signed.bin').write_bytes(data)
        subprocess.run(['java','-cp',str(private),'Signer',str(private),'sign'],env=env,check=True)
        return (private/'signature.bin').read_bytes()
    subprocess.run(['javac','-d',str(private),str(root/'Signer.java')],check=True)
    sign(b'export public certificate')
    cert=(private/'cert.der').read_bytes()
    key=(private/'key.der').read_bytes()
    data=lp(lp(U(algorithm)+lp(digest(parts))))+lp(lp(cert))+lp(b'')
    signer=lp(data)+lp(lp(U(algorithm)+lp(sign(data))))+lp(key)
    value=lp(lp(signer))
    pair=q(len(value)+4)+U(0x7109871a)+value
    size=q(len(pair)+24)
    block=size+pair+size+magic
    a,b,c=parts
    return a+block+b+c[:16]+U(len(a)+len(block))+c[20:]
def package(out,private):
    page=(project/'app/src/main/assets/Studio.html').read_text(encoding='utf-8')
    page=page.replace('<script>',"<script>\n'use strict';\n"+(root/'host.js').read_text(encoding='utf-8'))
    page=page.replace('Choose a destination','Saved in Downloads/smartCamera').replace('OFFLINE STUDIO','STUDIO · ANDROID')
    dex=build(page)
    stream=io.BytesIO()
    with zipfile.ZipFile(stream,'w',compression=zipfile.ZIP_DEFLATED) as z:
        z.writestr('AndroidManifest.xml',manifest())
        z.writestr('classes.dex',dex)
    data=stream.getvalue()
    assert data[-22:-18]==b'PK\x05\x06'
    central=struct.unpack_from('<I',data,len(data)-6)[0]
    apk=signed((data[:central],data[central:-22],data[-22:]),private)
    out.write_bytes(apk)
    print('Created',out.name,len(apk),'bytes')
if __name__=='__main__':
    if len(sys.argv)!=3:sys.exit('Usage: python standalone/package.py output.apk PRIVATE_KEY_DIRECTORY')
    package(Path(sys.argv[1]),Path(sys.argv[2]).resolve())
