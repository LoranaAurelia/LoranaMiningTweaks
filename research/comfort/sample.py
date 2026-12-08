"""Build a deterministic station replay set from the CrystalRoutes archives."""
import csv, hashlib, io, json, math, random, sys, zipfile
from pathlib import Path
root=Path(__file__).resolve().parents[2]
downloads=Path(sys.argv[1])/'downloads'
seen=set()
whole='--whole' in sys.argv
with Path(sys.argv[2]).open('x',encoding='ascii') as out:
 for path in sorted((root/'src/main/resources/offline').glob('*.json')):
  route=json.loads(path.read_text(encoding='utf8'))
  code=route['code']
  if whole and code not in ('D5JYHP','ZHYQ65'):continue
  seed=int.from_bytes(hashlib.sha256(code.encode()).digest()[:8],'big')
  rng=random.Random(seed)
  with zipfile.ZipFile(downloads/(route['id']+'.zip')) as z:
   def rows(name):
    return list(csv.DictReader(io.StringIO(z.read(name+'.csv').decode('utf-8-sig'))))
   pads=rows('路点')
   selected=pads if code in ('D5JYHP','ZHYQ65') else [rng.choice(pads)]
   groups={p['站号']:{} for p in selected}
   for r in rows('逐矿瞄点'):
    if r['站号'] in groups:
     groups[r['站号']][tuple(int(r[k]) for k in 'XYZ')]=int(r.get('类型')=='pane')
   for pad in selected:
    xyz=tuple(int(pad[k]) for k in 'XYZ')
    cells=sorted(groups[pad['站号']].items())
    key=(xyz,tuple(cells))
    if (not whole and key in seen) or not cells:continue
    seen.add(key)
    # Alternate arriving near a real ore and looking in an unrelated direction.
    theta=rng.uniform(0,2*math.pi)
    y=rng.uniform(-.9,.9)
    r=math.sqrt(1-y*y)
    look=[r*math.cos(theta),y,r*math.sin(theta)]
    if seed%2:
     p=rng.choice(cells)[0]
     look=[p[i]+.5-xyz[i]-[.5,2.27,.5][i]+rng.uniform(-.22,.22) for i in range(3)]
    split='test' if code in ('D5JYHP','ZHYQ65') or seed%5==0 else 'dev'
    print(code,pad['站号'],split,*look,*(v for p,pane in cells for v in (*[p[i]-xyz[i] for i in range(3)],pane)),file=out)
print(len(seen),'unique station layouts')

