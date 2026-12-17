"""Offline build for Huanliu. Needs Android SDK build tools 36, platform 36, JDK 17+, Python 3.10+."""
import gzip, hashlib, os, sys, zipfile, secrets, subprocess, tempfile
import xml.etree.ElementTree as ET
from pathlib import Path
ROOT=Path(__file__).resolve().parent
os.chdir(ROOT)
vendor=ROOT/'vendor'
version=ET.parse('AndroidManifest.xml').getroot().attrib['{http://schemas.android.com/apk/res/android}versionName']
emu='--emulator' in sys.argv
sdk=Path(os.environ.get('ANDROID_SDK_ROOT') or os.environ.get('ANDROID_HOME') or ROOT.parent/'sdk')
bt=sdk/'build-tools'/'36.0.0'
if not bt.exists():bt=sdk/'android-16'
android=sdk/'platforms'/'android-36'/'android.jar'
if not android.exists():android=sdk/'android-36'/'android.jar'
if not android.is_file():sys.exit("Set ANDROID_SDK_ROOT to an SDK with Android 36.")
exe=".exe" if os.name=='nt' else ""
checks={'mihomo-android-armv7-v1.19.35.gz':'d11dd4bca33ef7e4c1d09a990e2c03a3f0105300946c73bb7fc840c35d89e08f',
'mihomo-android-arm64-v8-v1.19.35.gz':'e4392f29e9f9858772570c5bac5e5e21d64e8cd7794759c2fdffad17a3201824',
'geoip.metadb':'de6886013220b48d57faeb6d9fe7ee4509bb819b6f9c194b85802338a060f5a0',
'geosite.dat':'565d7c61d6b9c2510de96df7676641859f8741244ef6288b07282d7d6d37a9ba',
'engine.jar':'2f7a957461b6d70c0005e2c35b78a1c97bef6c446704c0ee9393ce98e4958ba8'}
def check(f,digest):
    if not f.is_file():sys.exit(f"Missing {f.name}. Run python scripts/fetch.py first.")
    if hashlib.sha256(f.read_bytes()).hexdigest()!=digest:sys.exit(f'Checksum failed: {f.name}')
for f,h in checks.items():check(vendor/f,h)
def run(*cmd,env=None):subprocess.run(list(map(str,cmd)),check=True,env=env)
out=ROOT/'build'
out.mkdir(exist_ok=True)
keys=Path(os.environ.get('HUANLIU_SIGNING_DIR', ROOT/'.sign')).resolve()
keys.mkdir(exist_ok=True, parents=True)
ks=keys/'local.p12'
pw=keys/'password.txt'
if not ks.exists():
    with pw.open('x',encoding='ascii') as stream:stream.write(secrets.token_urlsafe(32))
    pw.chmod(0o600)
env=dict(os.environ,HUANLIU_LOCAL_PASS=pw.read_text(encoding='ascii').strip())
if not ks.exists():
    run('keytool','-genkeypair','-noprompt','-storetype','PKCS12','-keyalg','RSA','-keysize','3072',
        '-alias','huanliu','-keystore',ks,'-storepass:env','HUANLIU_LOCAL_PASS',
        '-validity','10000','-dname','CN=Huanliu Local Build',env=env)
cores={'armeabi-v7a':vendor/'mihomo-android-armv7-v1.19.35.gz',
       'arm64-v8a':vendor/'mihomo-android-arm64-v8-v1.19.35.gz'}
abi='universal'
if emu:
    core=vendor/'mihomo-android-amd64-v1.19.35.gz'
    check(core,'b1ebbd021eef483d04395cd51178ac2e875f31aeabb6325fbcc9bed852f21692')
    abi='x86_64'
    cores={abi:core}
apk=out/(f'Huanliu-{version}-'+abi+'.apk')
A=bt/('aapt2'+exe)
with tempfile.TemporaryDirectory(dir=out) as tmp:
    b=Path(tmp)
    gen,cl,dex=b/'gen',b/'classes',b/'dex'
    for p in (gen,cl,dex):p.mkdir()
    run(A,'compile','--dir','res','-o',b/'res.zip')
    run(A,'link','-o',b/'base.apk','-I',android,'--java',gen,'--manifest','AndroidManifest.xml',b/'res.zip')
    run('javac','-encoding','UTF-8','-g:none','--release','11','-cp',os.pathsep.join(map(str,[android,vendor/'engine.jar'])),
        '-d',cl,*Path('src').rglob('*.java'),*gen.rglob('*.java'))
    with zipfile.ZipFile(b/'in.jar','w') as jar, zipfile.ZipFile(vendor/'engine.jar') as y:
        for c in cl.rglob('*.class'):jar.write(c,c.relative_to(cl).as_posix())
        for m in y.namelist():
            if m.startswith('org/') and m.endswith('.class'):jar.writestr(m,y.read(m))
    run('java','-cp',bt/'lib/d8.jar','com.android.tools.r8.D8','--release','--min-api','33',
        '--lib',android,'--output',dex,b/'in.jar')
    with zipfile.ZipFile(b/'base.apk','a',compression=zipfile.ZIP_DEFLATED,compresslevel=5) as z:
        for d in dex.glob('*.dex'):z.write(d,d.name)
        for g in ('geoip.metadb','geosite.dat'):z.write(vendor/g,'assets/'+g)
        for f in [Path('LICENSE'),*Path('licenses').glob('*.txt')]:
            if f.is_file():z.write(f,'assets/licenses/'+f.name)
        for arch,core in cores.items():
            z.writestr('lib/'+arch+'/libmihomo.so',gzip.decompress(core.read_bytes()))
    run(bt/('zipalign'+exe),'-f','-P','16','4',b/'base.apk',b/'aligned.apk')
    signer=['java','--enable-native-access=ALL-UNNAMED','-jar',bt/'lib/apksigner.jar']
    run(*signer,'sign','--ks',ks,'--ks-pass','env:HUANLIU_LOCAL_PASS','--v4-signing-enabled','false','--out',apk,b/'aligned.apk',env=env)
    run(*signer,'verify','--verbose','--print-certs',apk)
    run(bt/('zipalign'+exe),'-c','-P','16','4',apk)
print(apk.name,hashlib.sha256(apk.read_bytes()).hexdigest())
