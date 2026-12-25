"""Sign only our local instrumentation APK to exercise a personal release on the disposable AVD."""
import os, subprocess, re, sys
from pathlib import Path
base=Path(os.environ['LOCALAPPDATA'])
bt=base/'Android/Sdk/build-tools/36.0.0'
keys=base/'smartCamera/signing'
apk=Path('app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk')
dest=Path('build')/('instrumentation-'+sys.argv[1]+'.apk')
if dest.exists():raise SystemExit("Use a new test artifact name")
cmd=['java','-jar',bt/'lib/apksigner.jar']
def cert(f):
    return re.search(r'certificate SHA-256 digest: (\w+)',subprocess.check_output(cmd+['verify','--print-certs',f],text=True)).group(1)
identity=cert('dist/smartCamera-2.6.apk')
subprocess.run(cmd+['sign','--ks',keys/'camera.p12','--ks-key-alias','camera','--ks-pass','env:SC_KEY_PASS','--v4-signing-enabled','false','--out',dest,apk],check=True,env=dict(os.environ,SC_KEY_PASS=(keys/'camera.pass').read_text(encoding='ascii').strip()))
assert cert(dest)==identity
print('Test APK signature matches the signed 2.6 release.')
