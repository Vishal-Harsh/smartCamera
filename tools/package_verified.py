"""Package the exact locally tested 2.7 universal build, retaining both signed 2.6 files."""
from pathlib import Path
import hashlib, os, re, shutil, subprocess, sys, zipfile

root = Path(__file__).resolve().parents[1]
os.chdir(root)
bt = Path(os.environ['ANDROID_HOME'])/'build-tools/36.0.0'
tag = sys.argv[1]
if not re.fullmatch('[a-zA-Z0-9_-]+',tag):
    raise ValueError("Expected local test run name")
candidate = Path('build')/('camera'+tag+'.apk')
target = Path('dist/smartCamera-2.7.apk')
arm = target.with_name('smartCamera-2.7-arm64.apk')
if target.exists() or arm.exists():
    raise SystemExit('Existing release preserved')
for filename in ['tests-'+tag,'charts-'+tag]:
    data = Path('build',filename+'.log').read_text(encoding='utf-8')
    assert 'INSTRUMENTATION_CODE: -1' in data and 'INSTRUMENTATION_RESULT: error=' not in data
    if filename.startswith('charts-'):
        assert data.count('12 JPEGs, preview MAE')==5
    else:
        for name in ['Night','HDR','Photo','Pro JPEG','Pro RAW','Glass','Portrait','Fast','Detail','Action',
                     'Before and after','Simulated full storage','Best Shot','Gallery exact deletion','Pro private JPEG recovery']:
            assert 'INSTRUMENTATION_RESULT: '+name+'=' in data,name
assert '0 errors,' in Path('app/build/reports/lint-results-debug.txt').read_text(encoding='utf-8')
assert 'Offline checks passed' in Path('build','verify-'+tag+'.log').read_text(encoding='utf-8')
def verify(file,version):
    meta = subprocess.check_output([bt/'aapt.exe','dump','badging',file],text=True,errors='replace')
    assert "name='in.smartcamera.photo.full' versionCode='"+version.replace('.','')+"' versionName='"+version+"'" in meta
    assert 'android.permission.INTERNET' not in meta and 'application-debuggable' not in meta
    info = subprocess.check_output(['java','-jar',bt/'lib/apksigner.jar','verify','--print-certs',file],text=True)
    return re.search(r'Signer #1 certificate SHA-256 digest: (\w+)',info).group(1)
old = verify('dist/smartCamera-2.6.apk','2.6')
assert verify('dist/smartCamera-2.6-arm64.apk','2.6')==old==verify(candidate,'2.7')
subprocess.run([bt/'zipalign.exe','-c','-P','16','4',candidate],check=True)
with zipfile.ZipFile(candidate) as apk:
    assert apk.testzip() is None
    assert len([n for n in apk.namelist() if n.startswith('assets/looks/')])==16
    for i in range(1,17):
        path=f'looks/{i}.rgb'
        assert apk.read('assets/'+path)==Path('app/src/main/filters',path).read_bytes()
with candidate.open('rb') as original,target.open('xb') as dest:
    shutil.copyfileobj(original,dest)
def digest(file):
    with file.open('rb') as source:return hashlib.file_digest(source,'sha256').hexdigest()
assert digest(candidate)==digest(target)
with Path('dist/SHA256SUMS.txt').open('a',encoding='utf8') as sums:
    sums.write(digest(target)+'  '+target.name+'\n')
subprocess.run([sys.executable,'build_arm64.py'],check=True)
assert verify(arm,'2.7')==old
print('Both signed 2.7 APKs match both 2.6 certificates. No Internet permission.')
print('ARM64 SHA256',digest(arm))
