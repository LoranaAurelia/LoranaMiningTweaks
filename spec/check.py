"""Check the implementation handoff fixtures. Does not test a running mod."""
from pathlib import Path
from decimal import Decimal
import json,hashlib,math
d=Path(__file__).resolve().parent
def read(n):return json.loads((d/n).read_text('utf-8-sig'))
def check(obj,s):
 if 'const' in s:assert obj==s['const']
 if 'enum' in s:assert obj in s['enum']
 t=s.get('type')
 if t=='object':
  assert set(obj)==set(s['required'])
  for k,v in obj.items():check(v,s['properties'][k])
 elif t=='array':
  assert isinstance(obj,list) and s['minItems']<=len(obj)<=s['maxItems']
  for x in obj:check(x,s['items'])
 elif t=='string':
  import re
  assert isinstance(obj,str) and re.fullmatch(s.get('pattern','.*'),obj)
 elif t=='integer':assert type(obj)==int and s['minimum']<=obj<=s['maximum']
 elif t=='number':assert type(obj) in (int,float) and math.isfinite(obj)
idx=read('index.example.json');route=read('ZHYQ65.route.json')
check(idx,read('index-v1.schema.json'));check(route,read('route-v1.schema.json'))
b=(d/'ZHYQ65.route.json').read_bytes();e=idx['entries'][0]
assert hashlib.sha256(b).hexdigest()==e['sha256'] and len(b)==e['bytes']
assert e['id']==route['id'] and e['code']==route['code']=='ZHYQ65'
ss=route['stations'];ids={s['id'] for s in ss}
assert len(ids)==len(ss)==e['stations']==36 and len(set(tuple(s['pad']) for s in ss))==36
assert all(p['parent'] in ids for p in route['optionalPads'])
seen={};rows=0
for i,s in enumerate(ss):
 assert s['next']==ss[(i+1)%len(ss)]['id']
 for h in s['hints']:
  assert h['ore'] in route['oreFilter'] and all(v-1e-6<=p<=v+1.000001 for v,p in zip(h['block'],h['aim']))
  assert seen.setdefault(tuple(h['block']),h['ore'])==h['ore'];rows+=1
assert len(seen)==1001 and rows==1056
cases=read('acceptance.json')['cases'];assert len(set(c['id'] for c in cases))==len(cases)
c=next(x for x in cases if x['id']=='LED-04')
v=[Decimal(str(q))*Decimal(str(p))*3600/c['seconds'] for q,p in zip(c['flawless'],c['netMillion'])]
assert v==list(map(lambda x:Decimal(str(x)),c['expectedMillionPerHour'])) and sum(v)==Decimal(str(c['expectedTotal']))
assert read('defaults.json')['guide']['reach']==4.4999
assert {'skyhanni','oneconfig'}<=set(read('dependency-candidates.json')['artifacts'])
print('Fixture checks passed:',len(ss),'stations,',len(seen),'unique blocks,',rows,'hints,',len(cases),'specified acceptance cases')

from matrix import build_matrix
targets=read('targets.json')
matrix=build_matrix(targets,read('dependency-candidates.json'))
print('Planned build targets:', ', '.join(v['id'] for v in matrix['include']))
print('Deferred:', ', '.join(targets['deferred']))
