"""Python 3.11 + Node 18+. Usage: python compare.py PATH_TO_CRYSTALROUTES NEW_OUTPUT.csv"""
from pathlib import Path
import csv, json, io, subprocess, sys, zipfile
root=Path(sys.argv[1])
index=json.loads((root/'duo-data.js').read_text('utf8').split('=',1)[1].strip().rstrip(';'))
with Path(sys.argv[2]).open('x',encoding='utf8',newline='') as result:
 proc=subprocess.Popen(['node',str(Path(__file__).with_name('compare.cjs'))],stdin=subprocess.PIPE,stdout=result,text=True,encoding='utf8')
 try:
  for key,code,*_ in index:
   with zipfile.ZipFile(root/'downloads'/(key+'.zip')) as z:
    def rows(name):return list(csv.DictReader(io.StringIO(z.read(name).decode('utf-8-sig'))))
    pads=rows('路点.csv');aims=rows('逐矿瞄点.csv')
    pos=lambda a:[int(a[k]) for k in 'XYZ']
    by={a['站号']:[] for a in pads}
    for a in aims:
     if int(a['首次计入']):by[a['站号']].append([pos(a),[float(a['aim'+k]) for k in 'XYZ'],int(a['层'])])
    for i,pad in enumerate(pads):
     record=[code,key,pad['站号'],pos(pads[i-1]),pos(pad),pos(pads[(i+1)%len(pads)]),by[pad['站号']]]
     proc.stdin.write(json.dumps(record)+'\n')
 finally:
  proc.stdin.close()
  if proc.wait():raise RuntimeError('search failed')
