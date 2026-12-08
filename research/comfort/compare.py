"""Print paired metrics for the stored per-station replays. Python 3.11."""
import csv
from pathlib import Path

root = Path(__file__).resolve().parent

def load(prefix):
    with (root / (prefix + '.csv')).open(encoding='utf8') as stream:
        rows = list(csv.DictReader(stream))
    items = {(r['route'], r['station']): r for r in rows}
    assert len(items) == len(rows)
    return items

def total(rows, key):
    return sum(float(r[key]) for r in rows)

def compare(prefix, label, select):
    a,b = (load(prefix + n) for n in ('12','13'))
    assert a.keys() == b.keys()
    keys = [k for k in a if select(a[k])]
    print(label, len(keys), 'stations')
    for table in (a,b):
        rows = [table[k] for k in keys]
        s = lambda name: total(rows,name)
        if prefix=='open':
            print('  first contact %.3f blocks, %.3f deg, already on ore %d, kept %d, stationary %d, misses %.3f%%' %
                  (s('distance')/len(keys),s('turn')/len(keys),s('already'),s('kept'),s('still'),100*s('miss')/(24*len(keys))))
            continue
        assert not s('invalid') and not s('left')
        assert all(a[k]['mined']==b[k]['mined'] for k in keys)
        n=s('mined')
        print('  %d hits, %.2f deg total, %.3f deg/hit, first %.3f deg, >90 %d, reversals %d, misses %.3f%%, promotion %.2f%%' %
              (n,s('turn'),s('turn')/n,s('first')/len(keys),s('over90'),s('reverse'),100*s('miss')/(24*n),100*s('promote')/(n-len(keys))))
    if prefix!='open':
        print('  less turn at',sum(float(b[k]['turn'])<float(a[k]['turn']) for k in keys),'stations')

for prefix in ('alpha','open'):
    compare(prefix,'All',lambda r:True)
    compare(prefix,'Separate evaluation',lambda r:r['split']=='test')
for code in ('D5JYHP','ZHYQ65'):
    compare('whole',code,lambda r:r['route']==code)

