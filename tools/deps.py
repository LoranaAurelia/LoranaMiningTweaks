"""Download pinned compile inputs, verifying Modrinth hashes. No installation."""
import hashlib,io,json,pathlib as P,subprocess,sys,zipfile,os
root=P.Path(__file__).resolve().parents[1]
data=json.loads((root/'spec/dependency-candidates.json').read_text('utf8'))
for game in sys.argv[1:] or [t['compile'] for t in json.loads((root/'spec/targets.json').read_text())['active']]:
 d=root/'.deps'/game
 d.mkdir(exist_ok=True,parents=True)
 def unpack(b):
  with zipfile.ZipFile(io.BytesIO(b)) as z:
   for n in z.namelist():
    if n.startswith('META-INF/jars/') and n.endswith('.jar'):
     f=d/P.Path(n).name
     if not f.exists():
      raw=z.read(n); f.write_bytes(raw);unpack(raw)
 for mod in ['oneconfig','skyhanni','polycompose','fabric-language-kotlin','hypixel-mod-api','fabric-api']:
  a=data['artifacts'][mod][game];f=d/a['filename']
  if not f.exists():
   print(game,mod,flush=True)
   tmp=f.with_suffix('.part')
   subprocess.run(['curl','-fsSL','--max-time','140','--retry','2',a['url'],'-o',str(tmp)],check=True)
   if hashlib.sha512(tmp.read_bytes()).hexdigest()!=a['sha512']:raise ValueError(tmp)
   os.replace(tmp,f)
  if hashlib.sha512(f.read_bytes()).hexdigest()!=a['sha512']:raise ValueError(f)
  unpack(f.read_bytes())
