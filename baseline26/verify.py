"""Run offline checks without the Android SDK. Does not type-check Android dependencies."""
import pathlib, subprocess, tempfile, zipfile, xml.etree.ElementTree as ET
root=pathlib.Path(__file__).resolve().parent
repo=root.parent
def run(*args,cwd=root):
    subprocess.run(args,check=True,cwd=cwd)
for path in (root/'app/src/main').rglob('*.xml'):
    ET.parse(path)
with tempfile.TemporaryDirectory() as d:
    folder=pathlib.Path(d)
    archive=folder/'test.zip'
    run('node','tests/studio.cjs',archive)
    run('node','tests/smoke.cjs')
    run('node',root/'tests/imaging.cjs',cwd=repo)
    run('node',root/'tests/enhance.cjs',cwd=repo)
    with zipfile.ZipFile(archive) as z:
        assert z.testzip() is None and z.read('one.txt')==b'test' and z.read('two.txt')==b'12345'
    code=subprocess.check_output(['node',root/'tests/lab.cjs'],cwd=repo,text=True).strip()
    src=root/'app/src/main/java/in/smartcamera/photo'
    legacy=repo/'legacy/android'
    run('javac','-encoding','UTF-8','--release','17','-d',folder,'tests/Check.java','tests/BurstTest.java','tests/PhotoLooksTest.java','tools/BakeLooks.java','tests/DetailTest.java',src/'Detail.java',src/'RawFusion.java',src/'PhotoLooks.java',legacy/'Looks.java',legacy/'Recipe.java',src/'Burst.java')
    run('java','-Dfile.encoding=UTF-8','-cp',folder,'Check',code)
    run('java','-cp',folder,'BurstTest')
    run('java','-cp',folder,'in.smartcamera.photo.BakeLooks','--verify')
    run('java','-cp',folder,'in.smartcamera.photo.PhotoLooksTest')
    run('java','-cp',folder,'in.smartcamera.photo.DetailTest')
print('Offline checks passed. Android build and hardware checks still required.')
