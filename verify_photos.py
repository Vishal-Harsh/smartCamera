"""Offline host checks for the still-photo module and its local LUTs. Requires JDK 17+."""
import pathlib, subprocess, tempfile
from xml.etree import ElementTree

root = pathlib.Path(__file__).resolve().parent
source = root/'app/src/main/java/in/smartcamera/photo'
def run(*argv):
    subprocess.run(argv, check=True, cwd=root)

for xml in (root/'app/src/main').rglob('*.xml'):
    ElementTree.parse(xml)
with tempfile.TemporaryDirectory() as classes:
    files=[source/(name+'.java') for name in ('Advisor','Burst','Detail','RawFusion','PhotoLooks','StagedDng','ZoomFilters')]
    checks=['BurstTest','PhotoLooksTest','DetailTest','Bench','QualityTest','MatrixTest']
    run('javac','-encoding','UTF-8','--release','17','-d',classes,'tools/BakeLooks.java',
        *files,*('tests/'+name+'.java' for name in checks))
    run('java','-cp',classes,'in.smartcamera.photo.BakeLooks','--verify')
    for name in checks:
        args=['app/src/main/filters'] if name=='MatrixTest' else []
        run('java','-cp',classes,('' if name=='BurstTest' else 'in.smartcamera.photo.')+name,*args)
print('Still-photo host checks passed. Android build and device verification are separate.')

