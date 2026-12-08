"""Assemble a private distribution directory. Never include game caches or user profiles."""
from pathlib import Path
import json,zipfile,hashlib,shutil,sys
root=Path(__file__).resolve().parents[1]
from lmt_version import VERSION,JAR,LABEL
out=root.parent/f'LMT-{VERSION}'
lanes=json.loads((root/'spec/targets.json').read_text())['active']
jar=root/'build/libs'/JAR
with zipfile.ZipFile(jar) as z:
 assert z.testzip() is None
 meta=json.loads(z.read('fabric.mod.json'))
 assert sorted(meta['depends']['minecraft'])==sorted('='+g for t in lanes for g in t['test'])
 assert meta['entrypoints']['client'][0].replace('.','/')+'.class' in z.namelist()
 assert meta['environment']=='client' and len([n for n in z.namelist() if n.startswith('offline/') and n.endswith('.json')])==254
 assert "survey.zip" in z.namelist()
 assert len(z.namelist())==len(set(z.namelist()))
jars=[jar]
sources=[root/n for n in ['README.md','SPEC.md','settings.gradle','build.gradle','gradle.properties','gradle-low.py','.gitignore','tools/lmt_version.py','tools/deps.py','tools/catalog.py','tools/survey.py','tools/patches.py','tools/check_income.py','tools/package.py']]
for name in ['.github/workflows','gradle/wrapper','src','spec','research','tools/smoke']:
 sources.extend(f for f in sorted((root/name).rglob('*')) if f.is_file() and '__pycache__' not in f.parts and not f.is_symlink())
sources.append(root/'TESTED.md')
print(out,len(sources),'source files',*[f.name for f in jars])
if '--write' not in sys.argv:sys.exit()
out.mkdir(exist_ok=False)
for f in jars+[root/'README.md',root/'TESTED.md']:shutil.copyfile(f,out/f.name)
# Keep the release notes' relative links usable outside the source archive.
docs=['SPEC.md','spec/PORTING.md','spec/targets.json','spec/dependency-candidates.json']
for f in [root/n for n in docs]+[f for f in sources if (root/'research/comfort') in f.parents]:
 target=out/f.relative_to(root)
 target.parent.mkdir(parents=True,exist_ok=True)
 shutil.copyfile(f,target)
def archive(name,files,base):
 with zipfile.ZipFile(out/name,'x',zipfile.ZIP_DEFLATED) as z:
  for f in files:z.write(f,f.relative_to(base).as_posix())
 with zipfile.ZipFile(out/name) as z:assert z.testzip() is None
archive(f'LMT-{LABEL}-source.zip',sources,root)

(out/'SHA256SUMS.txt').write_text(''.join(hashlib.sha256(f.read_bytes()).hexdigest()+ '  '+f.relative_to(out).as_posix()+'\n' for f in sorted(out.rglob('*')) if f.is_file()),'ascii')
