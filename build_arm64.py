"""Create an ARM64-only APK from the already verified universal 2.7 release.
Preserves every retained ZIP member byte-for-byte, aligns and signs with existing personal key.
No new key, device installation, or modification of the universal release.
"""
import hashlib
import os
from pathlib import Path
import re
import subprocess
import tempfile
import zipfile

root=Path(__file__).resolve().parent
source=root/'dist/smartCamera-2.7.apk'
target=root/'dist/smartCamera-2.7-arm64.apk'
local=Path.home()/'AppData/Local'
sdk=Path(os.environ.get('ANDROID_HOME',local/'Android/Sdk'))
bt=sdk/'build-tools/36.0.0'
private=local/'smartCamera/signing'
key=private/'camera.p12'
password=private/'camera.pass'
if not source.is_file() or not key.is_file() or not password.is_file():
    raise SystemExit('Verified release or existing signing credentials missing')
if target.exists():
    raise SystemExit('ARM64 release already exists; refusing to overwrite.')
def cert(path):
    output=subprocess.check_output(['java','-jar',bt/'lib/apksigner.jar','verify','--print-certs',path],text=True)
    match=re.search(r'Signer #1 certificate SHA-256 digest: ([a-fA-F0-9]+)',output)
    if not match:raise RuntimeError('Signature certificate unavailable')
    return match.group(1).lower()
def keep(name):
    return not name.startswith('lib/') or name.startswith('lib/arm64-v8a/')
def signature_entry(name):
    return name.upper()=='META-INF/MANIFEST.MF' or (name.startswith('META-INF/') and name.upper().endswith(('.RSA','.DSA','.EC','.SF')))
with tempfile.TemporaryDirectory(dir=root/'build') as d:
    scratch=Path(d)
    unsigned=scratch/'arm64-unsigned.apk';aligned=scratch/'arm64-aligned.apk';signed=scratch/target.name
    with zipfile.ZipFile(source) as original,zipfile.ZipFile(unsigned,'w',allowZip64=False) as out:
        removed=[]
        for info in original.infolist():
            if not keep(info.filename):
                removed.append(info.filename);continue
            if signature_entry(info.filename):continue
            out.writestr(info,original.read(info.filename))
        assert removed and any(x.startswith('lib/arm64-v8a/') for x in out.namelist())
    subprocess.run([bt/'zipalign.exe','-f','-P','16','4',unsigned,aligned],check=True)
    env=dict(os.environ,SC_KEY_PASS=password.read_text(encoding='ascii').strip())
    subprocess.run(['java','-jar',bt/'lib/apksigner.jar','sign','--ks',key,'--ks-pass','env:SC_KEY_PASS','--ks-key-alias','camera',
                    '--v4-signing-enabled','false','--out',signed,aligned],env=env,check=True)
    if cert(signed)!=cert(source):raise RuntimeError('Signing certificate differs')
    subprocess.run([bt/'zipalign.exe','-c','-P','16','4',signed],check=True)
    with zipfile.ZipFile(source) as original,zipfile.ZipFile(signed) as result:
        assert result.testzip() is None
        expected={n for n in original.namelist() if keep(n) and not signature_entry(n)}
        actual={n for n in result.namelist() if not signature_entry(n)}
        assert actual==expected,(actual-expected,expected-actual)
        for name in expected:
            if hashlib.sha256(original.read(name)).digest()!=hashlib.sha256(result.read(name)).digest():
                raise RuntimeError('Payload changed: '+name)
    metadata=subprocess.check_output([bt/'aapt.exe','dump','badging',signed],text=True,errors='replace')
    assert "name='in.smartcamera.photo.full' versionCode='27' versionName='2.7'" in metadata
    assert "native-code: 'arm64-v8a'" in metadata
    assert "uses-permission: name='android.permission.INTERNET'" not in metadata
    os.replace(signed,target)
digest=hashlib.sha256(target.read_bytes()).hexdigest()
with (target.parent/'SHA256SUMS.txt').open('a',encoding='utf8') as sums:sums.write(digest+'  '+target.name+'\n')
print(f'ARM64 APK verified: {target.name} ({target.stat().st_size/1e6:.1f} MB); all retained ZIP entries identical; same signing certificate')

