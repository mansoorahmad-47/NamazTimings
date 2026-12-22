"""Build the compact offline location index. Source GeoNames CC BY 4.0."""
from pathlib import Path
import zipfile,sqlite3,requests,gzip,shutil,re,collections
cache=Path('build/library')
cache.mkdir(exist_ok=True,parents=True)
def source(file):
    path=cache/file
    if not path.exists():
        r=requests.get('https://download.geonames.org/export/dump/'+file,timeout=180)
        r.raise_for_status()
        path.write_bytes(r.content)
    return path

regions={r[0]:r[1] for r in (x.split('\t') for x in source('admin1CodesASCII.txt').read_text(encoding='utf8').splitlines())}
countries={r[0]:r[4] for r in (x.split('\t') for x in source('countryInfo.txt').read_text(encoding='utf8').splitlines() if x and not x.startswith('#'))}
db=sqlite3.connect(cache/'places.db')
db.executescript('DROP TABLE IF EXISTS places; CREATE TABLE places(cc TEXT, name TEXT, region TEXT, lat REAL, lon REAL, zone TEXT, alias TEXT);')
def key(s):return re.sub('[^a-z0-9]','',s.lower())
pk=[]
for name,prov,lat,lon in re.findall(r'City\("([^"]+)", "([^"]+)", ([\d.]+), ([\d.]+)',Path('app/src/main/java/io/frontierlabs/namaz/core/Cities.kt').read_text()):
    pk.append(('PK',name,prov,float(lat),float(lon),'Asia/Karachi',None))
assert len(pk)>=64
rows=[(-1_000_000_000,r) for r in pk]
for cc in ('PK','cities15000'):
    archive=zipfile.ZipFile(source(cc+'.zip'))
    for line in archive.open(cc+'.txt'):
        r=line.decode().strip('\n').split('\t')
        code=r[8]
        if r[6]!='P' or r[7] in ('PPLQ','PPLW','PPLH') or not r[17] or (cc!='PK' and code=='PK'):continue
        name=r[2] or r[1]
        lat,lon=float(r[4]),float(r[5])
        if code=='PK' and any(key(p[1]).startswith(key(name)) and abs(lat-p[3])+abs(lon-p[4])<.13 for p in pk):continue
        region=regions.get(code+'.'+r[10],'')
        alias=next((x for x in r[3].split(',') if re.search('[\u0600-\u06ff]',x)),None) if code=='PK' else (r[1] if r[1]!=name else None)
        rows.append((-int(r[14] or '0'),(code,name,region,round(lat,5),round(lon,5),r[17],alias)))
rows.sort(key=lambda t:(t[1][0],t[0],t[1][1]))
db.executemany('INSERT INTO places VALUES(?,?,?,?,?,?,?)',(row for _,row in rows))
db.commit()
db.execute('VACUUM')
db.close()
assets=Path('app/src/main/assets')
with open(cache/'places.db','rb') as src,open(assets/'places.pack','wb') as dest:
    with gzip.GzipFile(fileobj=dest,mode='wb',mtime=0) as out:shutil.copyfileobj(src,out)
counts=collections.Counter(row[0] for _,row in rows)
(assets/'countries.tsv').write_text(''.join(f"{k}\t{countries.get(k,k)}\t{counts[k]}\n" for k in sorted(counts)),encoding='utf8')
print(len(counts),len(rows),counts['PK'],(assets/'places.pack').stat().st_size)
