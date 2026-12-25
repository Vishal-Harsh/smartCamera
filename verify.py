"""Run offline checks without the Android SDK. Does not type-check Android dependencies."""
import pathlib, subprocess, tempfile, zipfile, xml.etree.ElementTree as ET, sys
root=pathlib.Path(__file__).resolve().parent
def run(*args):
    subprocess.run(args,check=True,cwd=root)
run(sys.executable,'studio/build.py')
for path in (root/'app/src/main').rglob('*.xml'):
    ET.parse(path)
with tempfile.TemporaryDirectory() as d:
    folder=pathlib.Path(d)
    archive=folder/'test.zip'
    run('node','tests/studio.cjs',archive)
    run('node','tests/smoke.cjs')
    run('node','tests/capture.cjs')
    run('node','tests/imaging.cjs')
    run('node','tests/enhance.cjs')
    with zipfile.ZipFile(archive) as z:
        assert z.testzip() is None and z.read('one.txt')==b'test' and z.read('two.txt')==b'12345'
    code=subprocess.check_output(['node','tests/lab.cjs'],cwd=root,text=True).strip()
    src=root/'app/src/main/java/in/smartcamera/photo'
    legacy=root/'legacy/android'
    run('javac','-encoding','UTF-8','--release','17','-d',folder,'tests/Check.java','tests/BurstTest.java','tests/PhotoLooksTest.java','tools/BakeLooks.java','tests/DetailTest.java','tests/Bench.java','tests/QualityTest.java',src/'Advisor.java',src/'Detail.java',src/'RawFusion.java',src/'PhotoLooks.java',src/'StagedDng.java',src/'ZoomFilters.java',legacy/'Looks.java',legacy/'Recipe.java',src/'Burst.java')
    run('java','-Dfile.encoding=UTF-8','-cp',folder,'Check',code)
    run('java','-cp',folder,'BurstTest')
    run('java','-cp',folder,'in.smartcamera.photo.BakeLooks','--verify')
    run('java','-cp',folder,'in.smartcamera.photo.PhotoLooksTest')
    run('java','-cp',folder,'in.smartcamera.photo.DetailTest')
    run('java','-cp',folder,'in.smartcamera.photo.QualityTest')
print('Offline checks passed. Android build and hardware checks still required.')
