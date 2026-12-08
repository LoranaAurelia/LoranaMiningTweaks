"""Snapshot the existing static CrystalRoutes downloads for offline fallback."""
import json,re,sys,zipfile
from pathlib import Path
base=Path(sys.argv[1]).resolve()
dest=Path(__file__).resolve().parents[1]/'src/main/resources/offline'
index=(base/'duo-data.js').read_text('utf8').strip()
assert index.startswith('window.CRIndex=') and index.endswith(';')
rows=json.loads(index[15:-1])
out={}
for name,code,*_ in rows:
 assert re.fullmatch('[A-Z0-9]{6}',code) and re.fullmatch('[a-zA-Z0-9_-]+',name)
 with zipfile.ZipFile(base/'downloads'/(name+'.zip')) as z:
  text=z.read(name+'.txt').decode('utf-8-sig').strip().strip('%')
  pads=[dict(zip('xyz',map(int,t.split(':')),strict=True)) for t in text.split('%')]
  wp=z.read(name+'.wp.txt').decode('utf-8-sig').strip() if name+'.wp.txt' in z.namelist() else None
 ores=sorted(set(name.split('_'))&set('Ruby Topaz Amber Jade Sapphire Amethyst Mithril'.split()))
 assert ores and code not in out and len(set(tuple(p.values()) for p in pads))==len(pads)
 out[code]=dict(code=code,id=name,pads=pads,ores=ores,wp=wp,source='内置离线快照 · CrystalRoutes')
print(dest,len(out),sum(len(x['pads']) for x in out.values()),'new files only')
if '--write' in sys.argv:
 dest.mkdir(exist_ok=False)
 for c,obj in out.items():(dest/(c+'.json')).write_text(json.dumps(obj,ensure_ascii=False,separators=(',',':')),encoding='utf8')
