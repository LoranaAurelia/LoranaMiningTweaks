"""Compile the exact same sources against Mojang patch clients, without launching a window."""
import hashlib,json,os,subprocess,tempfile
from pathlib import Path
root=Path(__file__).resolve().parents[1]
path=root/'.deps/patches'
path.mkdir(exist_ok=True)
def get(url):
 return subprocess.check_output(['curl','-fsSL','--max-time','120','--retry','1',url])
def checked(url,sha):
 b=get(url)
 if hashlib.sha1(b).hexdigest()!=sha:raise ValueError(url)
 return b
manifest=json.loads(get('https://piston-meta.mojang.com/mc/game/version_manifest_v2.json'))
lane=next(t for t in json.loads((root/'spec/targets.json').read_text())['active'] if t['id']=='26.1')
for v in lane['test']:
 if v==lane['compile']:continue
 meta=next(x for x in manifest['versions'] if x['id']==v)
 info=json.loads(checked(meta['url'],meta['sha1']))['downloads']['client']
 jar=path/(v+'.jar')
 if not jar.exists():jar.write_bytes(checked(info['url'],info['sha1']))
 assert hashlib.sha1(jar.read_bytes()).hexdigest()==info['sha1']
 print(v,'verified client',flush=True)
 cp=(root/'mc26_1/build/patch-classpath.txt').read_text('utf8')
 paths=[str(jar)]+[f for f in cp.split(os.pathsep) if 'minecraft-client' not in Path(f).name.lower() and 'minecraft-merged' not in Path(f).name.lower()]
 sources=[str(f) for f in (root/'src/main/java').rglob('*.java')]
 with tempfile.TemporaryDirectory(dir=path) as tmp:
  args=['--release','25','-encoding','UTF-8','-proc:none','-classpath',os.pathsep.join(paths),'-d',tmp,*sources]
  argfile=Path(tmp)/'args'
  argfile.write_text('\n'.join('"'+a.replace(chr(92),'/')+'"' for a in args),encoding='utf8')
  subprocess.run(['javac','@'+str(argfile)],check=True)
 print(v,'source compatibility passed')
