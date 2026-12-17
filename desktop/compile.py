"""Windows helper for the matching release APK. Uses the in-box .NET Framework C# compiler."""
import os, pathlib, hashlib, subprocess, tempfile,sys
import xml.etree.ElementTree as ET
P=pathlib.Path
here=P(__file__).resolve().parent
out=here.parent/'build'
test='--emulator' in sys.argv or '--test' in sys.argv
abi='x86_64' if '--emulator' in sys.argv else 'armeabi-v7a'
version=ET.parse(here.parent/'AndroidManifest.xml').getroot().attrib['{http://schemas.android.com/apk/res/android}versionName']
apk=out/(f'Huanliu-{version}-'+abi+'.apk')
digest='test-only' if '--test' in sys.argv else hashlib.sha256(apk.read_bytes()).hexdigest()
text=(here/'WatchTool.cs').read_text(encoding='utf8').replace('APK_DIGEST_HERE',digest).replace('APK_FILENAME_HERE',apk.name)
compiler=P(os.environ['WINDIR'])/'Microsoft.NET/Framework64/v4.0.30319/csc.exe'
if test:text=text.replace('armeabi-v7a','x86_64')
with tempfile.TemporaryDirectory(dir=out) as b:
    lib=P(b)/'WatchTool.cs'
    lib.write_text(text,encoding="utf-8-sig")
    target=out/('TransferTest.exe' if test else 'Huanliu-Setup.exe')
    source=here.parent/'tests/TransferTest.cs' if test else here/'Assistant.cs'
    args=[compiler,'/nologo','/optimize+','/codepage:65001','/target:'+('exe' if test else 'winexe'),
        '/platform:anycpu','/out:'+str(target),'/r:System.Windows.Forms.dll','/r:System.Drawing.dll',
        '/r:System.IO.Compression.FileSystem.dll',lib,source]
    subprocess.run(args,check=True)
    print(target.name,hashlib.sha256(target.read_bytes()).hexdigest())
