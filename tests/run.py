"""Run the JVM tests on a host with Python 3.10+ and JDK 17+."""
import os
import pathlib
import subprocess
import sys

root = pathlib.Path(__file__).resolve().parents[1]
os.chdir(root)
here = root / 'tests'
src = root / 'src' / 'cn' / 'huanliu' / 'watch'
classes = root / 'build' / 'test-classes'
classes.mkdir(parents=True, exist_ok=True)
jar = root / 'vendor' / 'engine.jar'
subprocess.run(['javac', '--release', '11', '-encoding', 'UTF-8', '-cp', jar, '-d', classes,
    *[src / (f+'.java') for f in ('Library', 'Core', 'Meter', 'Profile', 'Receive')], *here.glob('*.java')],check=True)

def run(cls,*args):
    subprocess.run(['java', '-cp', os.pathsep.join(map(str,[classes,jar])), 'cn.huanliu.watch.'+cls,*args],check=True,timeout=75)

run('LibraryTest')
run('ImportTest')
if len(sys.argv)>1:
    run('Smoke',pathlib.Path(sys.argv[1]).resolve(),root/'build'/'test-home')
if sys.platform == 'win32':
    subprocess.run([sys.executable,'desktop/compile.py','--test'],check=True)
    run('ReceiveTest',root/'build'/'TransferTest.exe')
