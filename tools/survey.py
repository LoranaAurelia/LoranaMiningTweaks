"""Build the optional lobby survey reference from matching CrystalRoutes archives."""
from pathlib import Path
import csv, io, json, struct, sys, zipfile

root = Path(__file__).resolve().parents[1] / 'src/main/resources'
base = Path(sys.argv[1]).resolve()
target = root / 'survey.zip'
print('New reference archive', target)
ores = 'Ruby Topaz Amber Jade Sapphire Amethyst Mithril'.split()
entries = {}
total = 0
for path in sorted((root/'offline').glob('*.json')):
    route = json.loads(path.read_text('utf8'))
    with zipfile.ZipFile(base/'downloads'/(route['id']+'.zip')) as z:
        def rows(name):
            return list(csv.DictReader(io.StringIO(z.read(name+'.csv').decode('utf-8-sig'))))
        pads = rows('路点')
        samples = rows('逐矿瞄点')
    def xyz(row):
        return tuple(int(row[k]) for k in 'XYZ') if 'X' in row else tuple(row[k] for k in 'xyz')
    assert [xyz(p) for p in pads] == [xyz(p) for p in route['pads']], path
    grouped = {p['站号']: [] for p in pads}
    seen = set()
    for row in samples:
        if row['首次计入'] != '1':
            continue
        ore = row.get('宝石') or route['ores'][0]
        assert ore in route['ores'] and xyz(row) not in seen
        seen.add(xyz(row))
        grouped[row['站号']].append((*xyz(row),ores.index(ore)))
    data = bytearray(struct.pack('>H',len(pads)))
    for pad in pads:
        points = grouped[pad['站号']]
        assert len(points) == int(pad['新增']), path
        data.extend(struct.pack('>HHHH',*xyz(pad),len(points)))
        for point in points:
            data.extend(struct.pack('>HHHB',*point))
    entries[route['code']+'/'+route['id']] = data
    total += len(seen)
print(len(entries),'routes,',total,'planned ore cells (unique per route)')
if '--write' in sys.argv:
    with zipfile.ZipFile(target,'x') as z:
        for key, data in entries.items():
            z.writestr(zipfile.ZipInfo(key),data,compress_type=zipfile.ZIP_DEFLATED)

