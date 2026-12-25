"""Build the archived Camera2 edition with its Studio and shared Pro code."""
import argparse,os,sys,subprocess,zipfile,shutil,secrets,xml.etree.ElementTree as ET
from pathlib import Path
from tempfile import TemporaryDirectory
base=Path(__file__).resolve().parent.parent
main=base/'app/src/main'
def run(*args):subprocess.run([str(x) for x in args],check=True)
def build(target,private,w,online):
    sdk=Path(os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT') or Path.home()/'AppData/Local/Android/Sdk')
    tool=sdk/'build-tools/36.0.0'
    suffix='.exe' if os.name=='nt' else ''
    gradle=shutil.which('gradle')
    if not gradle and os.name=='nt' and 'LOCALAPPDATA' in os.environ:
        cached=Path(os.environ['LOCALAPPDATA'])/'smartCamera/tools/gradle-9.4.1/bin/gradle.bat'
        if cached.is_file():gradle=cached
    if not gradle or not (tool/('aapt'+suffix)).is_file():
        raise SystemExit('Set ANDROID_HOME to an SDK with Build Tools 36.0.0 and install Gradle 9.4.1.')
    run(sys.executable,base/'studio/build.py')
    ns='http://schemas.android.com/apk/res/android'
    ET.register_namespace('android',ns)
    xml=ET.parse(main/'AndroidManifest.xml');root=xml.getroot()
    def A(s):return '{'+ns+'}'+s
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
    options=[] if online else ['--offline']
    run(gradle,'-p',base,*options,f'-Pcamera2Workspace={w}',':app:assembleRelease')
    unsigned=w/'build/outputs/apk/release/app-release-unsigned.apk'
    private.mkdir(exist_ok=True,parents=True)
    key=private/'studio.p12';password=private/'debug.pass'
    if not password.exists():password.write_text(secrets.token_urlsafe(32),encoding='ascii')
    os.environ['SC_PASS']=password.read_text(encoding='ascii').strip()
    if not key.exists():
        run('keytool','-genkeypair','-alias','studio','-keyalg','RSA','-keysize','3072','-validity','3650','-keystore',key,'-storetype','PKCS12','-storepass:env','SC_PASS','-dname','CN=smartCamera Development')
    def signer(*args):run('java','-jar',tool/'lib/apksigner.jar',*args)
    signer('sign','--ks',key,'--ks-key-alias','studio','--ks-pass','env:SC_PASS','--v4-signing-enabled','false','--out',w/'signed.apk',unsigned)
    signer('verify','--verbose',w/'signed.apk')
    manifest=subprocess.check_output([str(tool/('aapt'+suffix)),'dump','badging',str(w/'signed.apk')],text=True)
    assert "launchable-activity: name='in.smartcamera.photo.CameraActivity'" in manifest
    assert "android.permission.INTERNET" not in manifest
    assert "sdkVersion:'31'" in manifest
    run(tool/('zipalign'+suffix),'-c','-P','16','4',w/'signed.apk')
    with zipfile.ZipFile(w/'signed.apk') as z:
        assert z.testzip() is None
        assert z.read('assets/Studio.html')==(main/'assets/Studio.html').read_bytes()
        dex=[z.read(name) for name in z.namelist() if name.startswith('classes') and name.endswith('.dex')]
        for name in ['CameraActivity','ProActivity','StudioActivity','Burst','Photos','Stack']:
            assert any(('Lin/smartcamera/photo/'+name+';').encode() in part for part in dex)
    shutil.copyfile(w/'signed.apk',target)
    print('Verified',target)
if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('target',type=Path)
    parser.add_argument('private_key_directory',type=Path)
    parser.add_argument('--online',action='store_true',help='Download missing Gradle dependencies')
    args=parser.parse_args()
    with TemporaryDirectory() as w:
        build(args.target.resolve(),args.private_key_directory.resolve(),Path(w),args.online)
