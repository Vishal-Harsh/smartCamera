"""Run on a connected Windows PC with Android SDK installed. Safe to rerun."""
import os, subprocess, re, hashlib, sys, zipfile, shutil
from pathlib import Path

root=Path(__file__).resolve().parent
os.chdir(root)
local=Path(os.environ.get('LOCALAPPDATA',Path.home()/'AppData/Local'))
cache=local/'smartCamera'/'tools'
def sign_personal(tools):
    private=local/'smartCamera'/'signing'
    key=private/'camera.p12'
    password=private/'camera.pass'
    if not key.is_file() or not password.is_file():
        raise SystemExit('Existing personal signing key or password missing. Restore your private backup; no new key will be generated.')
    env=dict(os.environ,SC_KEY_PASS=password.read_text(encoding='ascii').strip())
    unsigned=root/'app/build/outputs/apk/release/app-release-unsigned.apk'
    signed=unsigned.with_name('smartCamera-2.7.apk')
    subprocess.run(['java','-jar',tools/'lib/apksigner.jar','sign','--ks',key,
                    '--ks-pass','env:SC_KEY_PASS','--ks-key-alias','camera','--v4-signing-enabled','false',
                    '--out',signed,unsigned],env=env,check=True)
    subprocess.run([tools/'zipalign.exe','-c','-P','16','4',signed],check=True)
    def certificate(apk):
        output=subprocess.check_output(['java','-jar',tools/'lib/apksigner.jar','verify','--print-certs',apk],text=True)
        match=re.search(r'Signer #1 certificate SHA-256 digest: ([a-fA-F0-9]+)',output)
        if not match:raise SystemExit('Cannot establish signing identity.')
        return match.group(1).lower()
    previous=root/'dist/smartCamera-2.6.apk'
    if not previous.is_file():
        previous=root/'baseline26/dist/smartCamera-2.6.apk'
    if not previous.is_file() or certificate(previous)!=certificate(signed):
        raise SystemExit('Signing certificate differs from 2.6. No upgrade published.')
    return signed
def find(paths,exe):
    return next((Path(p) for p in paths if p and (Path(p)/exe).is_file()),None)
def main():
    if os.name!='nt':raise SystemExit('Use the Gradle instructions in README.md on non-Windows systems.')
    paths=[os.environ.get('ANDROID_HOME'),os.environ.get('ANDROID_SDK_ROOT'),local/'Android/Sdk',Path.home()/'AppData/Local/Android/Sdk']
    android=find(paths,'platforms/android-37.0/android.jar') or find(paths,'platforms/android-37/android.jar') or find(paths,'cmdline-tools/latest/bin/sdkmanager.bat')
    if not android:
        raise SystemExit('Install Android Studio with Android SDK Platform 37 and Build-Tools 36.0.0, or set ANDROID_HOME to the installed SDK. Then rerun this file.')
    os.environ['ANDROID_HOME']=os.environ['ANDROID_SDK_ROOT']=str(android)
    candidates=[os.environ.get('JAVA_HOME'),Path(os.environ.get('ProgramFiles','C:/Program Files'))/'Android/Android Studio/jbr',local/'Programs/Android Studio/jbr']
    for folder in ['Eclipse Adoptium','Java','Microsoft']:
        candidates.extend((Path(os.environ.get('ProgramFiles','C:/Program Files'))/folder).glob('jdk*'))
    for java in candidates:
        if not java or not (Path(java)/'release').exists():continue
        match=re.search(r'JAVA_VERSION="(\d+)',(Path(java)/'release').read_text())
        if match and 17<=int(match.group(1))<=25:
            os.environ['JAVA_HOME']=str(java)
            os.environ['PATH']=str(Path(java)/'bin')+os.pathsep+os.environ['PATH']
            break
    else:raise SystemExit('Install a JDK 17 or 21, or use Android Studio with a bundled JDK 17 or 21.')
    print('Using',android,'and',java,flush=True)
    tools=android/'build-tools/36.0.0'
    if not any((android/'platforms'/v/'android.jar').exists() for v in ['android-37.0','android-37']) or not (tools/'apksigner.bat').exists():
        raise SystemExit('In Android Studio SDK Manager install Android SDK Platform 37 and Build-Tools 36.0.0.')

    cache.mkdir(parents=True,exist_ok=True)
    gradle=cache/'gradle-9.4.1/bin/gradle.bat'
    if not gradle.is_file():
        raise SystemExit('Local Gradle 9.4.1 required for offline build.')
    apk=root/'app/build/outputs/apk/debug/app-debug.apk'
    personal='--personal' in sys.argv
    task=':app:assembleRelease' if personal else ':app:assembleDebug'
    with (root/'build-log-2.7.txt').open('w',encoding='utf8') as log:
        proc=subprocess.Popen([str(gradle),'--offline','--no-daemon','--max-workers=2','--console=plain',task],stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,errors='replace')
        for line in proc.stdout:
            print(line,end='',flush=True)
            log.write(line)
            log.flush()
        if proc.wait():raise SystemExit('Build failed. See build-log-2.7.txt for details.')
    if personal:apk=sign_personal(tools)
    subprocess.run([str(tools/'apksigner.bat'),'verify','--verbose',str(apk)],check=True)
    if personal:
        metadata=subprocess.check_output([str(tools/'aapt.exe'),'dump','badging',str(apk)],text=True,errors='replace')
        if "name='in.smartcamera.photo.full' versionCode='27' versionName='2.7'" not in metadata:
            raise SystemExit('Unexpected application ID or version. Release not published.')
        if "uses-permission: name='android.permission.INTERNET'" in metadata:
            raise SystemExit('Internet permission unexpectedly present. Release not published.')
        with zipfile.ZipFile(apk) as archive:
            expected={f'assets/looks/{i}.rgb' for i in range(1,17)}
            if {n for n in archive.namelist() if n.startswith('assets/looks/')}!=expected:
                raise SystemExit('Missing filter assets')
            for name in expected:
                if archive.read(name)!=(root/'app/src/main/filters'/name[7:]).read_bytes():
                    raise SystemExit('Filter asset mismatch: '+name)
        destination=root/'dist/smartCamera-2.7.apk'
        destination.parent.mkdir(exist_ok=True)
        if destination.exists():raise SystemExit('Release already exists. Preserving existing file.')
        shutil.copy2(apk,destination)
        sums=destination.parent/'SHA256SUMS.txt'
        with destination.open('rb') as f:digest=hashlib.file_digest(f,'sha256').hexdigest()
        old=sums.read_text(encoding='utf8').splitlines() if sums.exists() else []
        sums.write_text('\n'.join([x for x in old if not x.endswith(destination.name)]+[digest+'  '+destination.name])+'\n',encoding='utf8')
        apk=destination
    print('Verified photo app:',apk)
    if '--no-open' not in sys.argv:os.startfile(str(apk.parent))
if __name__=='__main__':
    try:main()
    except Exception as e:sys.exit(str(e))

