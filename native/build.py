"""Build the Android framework edition without third-party dependencies."""
import os,sys,subprocess,zipfile,shutil,secrets,xml.etree.ElementTree as ET
from pathlib import Path
from tempfile import TemporaryDirectory
base=Path(__file__).resolve().parent.parent
main=base/'app/src/main'
src=main/'java/in/smartcamera/photo'
sdk=Path(os.environ.get('ANDROID_HOME') or Path.home()/'AppData/Local/Android/Sdk')
tool=max((p for p in (sdk/'build-tools').iterdir() if p.name.replace('.','').isdigit()),key=lambda p:tuple(map(int,p.name.split('.'))))
framework=max((sdk/'platforms').glob('android-*/android.jar'),key=lambda p:float(p.parent.name[8:]))
def run(*args):subprocess.run([str(x) for x in args],check=True)
def build(target,private,w):
    private.mkdir(exist_ok=True,parents=True)
    run(sys.executable,base/'studio/build.py')
    ns='http://schemas.android.com/apk/res/android'
    ET.register_namespace('android',ns)
    xml=ET.parse(main/'AndroidManifest.xml');root=xml.getroot()
    def A(s):return '{'+ns+'}'+s
    root.set('package','in.smartcamera.photo')
    for p in root.findall('uses-permission'):
        if p.get(A('name'))=='android.permission.INTERNET':root.remove(p)
    app=root.find('application')
    for activity in app.findall('activity'):
        if activity.get(A('name'))=='.MainActivity':
            activity.set(A('name'),'.CameraActivity')
        else:
            app.remove(activity)
    ET.SubElement(app,'activity',{A('name'):'.ProActivity',A('exported'):'false',A('screenOrientation'):'portrait'})
    ET.SubElement(app,'activity',{A('name'):'.StudioActivity',A('exported'):'false',A('configChanges'):'orientation|screenSize|keyboardHidden'})
    ET.SubElement(root,'uses-permission',{A('name'):'android.permission.RECORD_AUDIO'})
    ET.SubElement(root,'uses-feature',{A('name'):'android.hardware.microphone',A('required'):'false'})
    xml.write(w/'AndroidManifest.xml',encoding='utf-8',xml_declaration=True)
    run(tool/'aapt2.exe','compile','--dir',main/'res','-o',w/'res.zip')
    run(tool/'aapt2.exe','link','-I',framework,'--manifest',w/'AndroidManifest.xml','--min-sdk-version','31','--target-sdk-version','35','--version-code','5','--version-name','0.5','-A',main/'assets','-o',w/'unsigned.apk',w/'res.zip')
    sources=[s for s in src.glob('*.java') if s.stem not in ['MainActivity','Vision','Coach','Codes','GalleryActivity','PhotoLooks','SlowActivity','VideoActivity']]
    sources.extend(base/'legacy/android'/name for name in ('Looks.java','Recipe.java','StudioActivity.java'))
    sources.extend(sorted((base/'native').glob('*.java')))
    classes=w/'classes';classes.mkdir()
    run('javac','-encoding','UTF-8','--release','17','-cp',framework,'-d',classes,*sources)
    with zipfile.ZipFile(w/'classes.jar','w') as z:
        for c in classes.rglob('*.class'):z.write(c,c.relative_to(classes))
    run('java','-cp',tool/'lib/d8.jar','com.android.tools.r8.D8','--min-api','31','--lib',framework,'--output',w,w/'classes.jar')
    with zipfile.ZipFile(w/'unsigned.apk','a') as z:z.write(w/'classes.dex','classes.dex')
    run(tool/'zipalign.exe','-f','4',w/'unsigned.apk',w/'aligned.apk')
    key=private/'studio.p12';password=private/'debug.pass'
    if not password.exists():password.write_text(secrets.token_urlsafe(32),encoding='ascii')
    os.environ['SC_PASS']=password.read_text(encoding='ascii').strip()
    if not key.exists():
        run('keytool','-genkeypair','-alias','studio','-keyalg','RSA','-keysize','3072','-validity','3650','-keystore',key,'-storetype','PKCS12','-storepass:env','SC_PASS','-dname','CN=smartCamera Development')
    def signer(*args):run('java','-jar',tool/'lib/apksigner.jar',*args)
    signer('sign','--ks',key,'--ks-key-alias','studio','--ks-pass','env:SC_PASS','--v4-signing-enabled','false','--out',w/'signed.apk',w/'aligned.apk')
    signer('verify','--verbose',w/'signed.apk')
    manifest=subprocess.check_output([str(tool/'aapt.exe'),'dump','badging',str(w/'signed.apk')],text=True)
    assert "launchable-activity: name='in.smartcamera.photo.CameraActivity'" in manifest
    assert "android.permission.INTERNET" not in manifest
    assert "sdkVersion:'31'" in manifest
    run(tool/'zipalign.exe','-c','4',w/'signed.apk')
    with zipfile.ZipFile(w/'signed.apk') as z:
        assert z.testzip() is None
        assert z.read('assets/Studio.html')==(main/'assets/Studio.html').read_bytes()
        dex=z.read('classes.dex')
        for name in ['CameraActivity','ProActivity','StudioActivity','Burst','Photos','Stack']:
            assert ('Lin/smartcamera/photo/'+name+';').encode() in dex
    shutil.copyfile(w/'signed.apk',target)
    print('Verified',target)
if __name__=='__main__':
    if len(sys.argv)!=3:sys.exit('python native/build.py target.apk private-key-directory')
    with TemporaryDirectory(dir=base.parent) as w:build(Path(sys.argv[1]).resolve(),Path(sys.argv[2]).resolve(),Path(w))
