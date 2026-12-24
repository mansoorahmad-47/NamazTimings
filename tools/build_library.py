"""Build the offline library. Run at the project root with Python 3.11+, requests,
numpy and scikit-learn. Sources are cached under build/library for inspection.
The model only retrieves original records. It cannot generate religious text.
"""
import os, re, gzip, json, shutil, sqlite3, pathlib, unicodedata, hashlib
import xml.etree.ElementTree as ET
import requests
os.environ["OPENBLAS_NUM_THREADS"] = "3"
import numpy as np
from sklearn.decomposition import TruncatedSVD
from sklearn.feature_extraction.text import TfidfVectorizer
from sklearn.preprocessing import normalize

cache = pathlib.Path("build/library")
cache.mkdir(parents=True,exist_ok=True)
assets = pathlib.Path("app/src/main/assets")
licenses = assets / "licenses"
sources = {}

def fetch(name,url):
    file = cache / name
    if not file.exists():
        r = requests.get(url,timeout=120)
        r.raise_for_status()
        file.write_bytes(r.content)
    b = file.read_bytes()
    sources[name] = {"url":url,"sha256":hashlib.sha256(b).hexdigest()}
    return b

def data(name,url):
    return json.loads(fetch(name,url))

def fold(text):
    text = unicodedata.normalize('NFKD', text.lower())
    table = str.maketrans('يكىٱہ','یکیاه')
    return ''.join(c for c in text.translate(table) if c != 'ـ' and unicodedata.category(c)[0]!='M')

db = cache/'deen.db'
if db.exists(): db.unlink()
con = sqlite3.connect(db)
con.executescript("""
CREATE TABLE surah(id INTEGER PRIMARY KEY, name TEXT, ar TEXT, start INTEGER, count INTEGER, slug TEXT);
CREATE TABLE verse(id INTEGER PRIMARY KEY, surah INTEGER, ayah INTEGER, juz INTEGER, ar TEXT, kanz TEXT, hasan TEXT, jun TEXT, pick TEXT, yusuf TEXT, noor TEXT, junNotes TEXT, noorNotes TEXT, rowwad TEXT, rowwadNotes TEXT);
CREATE TABLE hadith(id INTEGER PRIMARY KEY, book TEXT, num TEXT, section TEXT, ar TEXT, en TEXT, ur TEXT, grades TEXT, UNIQUE(book,num));
CREATE TABLE names(id INTEGER PRIMARY KEY, ar TEXT, latin TEXT, meaning TEXT);
CREATE TABLE terms(word TEXT PRIMARY KEY, idf REAL, postings BLOB, semantic BLOB);
CREATE TABLE model(id INTEGER PRIMARY KEY, vectors BLOB);
CREATE TABLE credits(name TEXT PRIMARY KEY, notice TEXT);
""")
text=fetch("quran2.txt","https://tanzil.net/pub/download/index.php?quranType=uthmani&outType=txt-2&agree=true&marks=true&sajdah=true&rub=true&tatweel=true").decode()
notice=text[text.index("# PLEASE"):]
con.execute("insert into credits values('Tanzil',?)",(notice,))
(licenses/"tanzil.txt").write_bytes(notice.encode())
meta=ET.fromstring(fetch('meta.xml','https://tanzil.net/res/text/metadata/quran-data.xml'))
suras = [x.attrib for x in meta.findall('./suras/sura')]
juz = {(int(x.get("sura")),int(x.get("aya"))):int(x.get("index")) for x in meta.findall('./juzs/juz')}
src = fetch('quranNames','https://www.dawateislami.net/quran/surah-al-baqarah/ayat-2/translation-1/tafseer').decode()
slugs=list(dict.fromkeys(re.findall(r'/quran/(surah-[^/?"]+)/ayat-1/translation-1/tafseer',src)))
assert len(suras)==len(slugs)==114 and len(juz)==30
for c,slug in zip(suras,slugs):
    con.execute("insert into surah values(?,?,?,?,?,?)",(c['index'],c['tname'],c['name'],int(c['start'])+1,c['ayas'],slug))
editions=['ur-kanzuliman','ur-mahmudulhasan','ur-junagarhi','en-pickthall','en-yusuf-ali','en-saheeh']
index = data('trans.json','https://quran-json.risanb.com/translations/index.json')
versions = [t for t in index['editions'] if t['path'].strip('/').split('/')[-1] in editions]
assert len(versions)==6 and all(t['license']['status']=='granted' for t in versions)
(licenses/'translations.json').write_text(json.dumps(versions,ensure_ascii=False,indent=2),encoding="utf8")
(licenses/'quran-json.txt').write_bytes(fetch('qsource','https://raw.githubusercontent.com/risan/quran-json/main/LICENSE.txt'))
tr=[data(e+'.json','https://quran-json.risanb.com/translations/'+e+'/quran.json') for e in editions]
rowwad=ET.fromstring(fetch('rowwad.xml','https://quranenc.com/downloads/xml/english_rwwad_v1.0.22-xml.1.xml'))
(licenses/'rowwad.xml').write_bytes(ET.tostring(rowwad.find('meta'),encoding='utf-8'))
extra={(int(c.attrib['number']),int(v.attrib['number'])):(v.findtext('translation'),v.findtext('footnotes') or '')
       for c in rowwad.findall('./sura_list/sura') for v in c.findall('aya')}
assert len(extra)==6236 and all(t.strip() for t,n in extra.values())
docs=[]
for row in text.splitlines():
    if not row or row.startswith('#'):continue
    s,a,ar=row.split('|',2)
    s,a=int(s),int(a)
    j=juz.get((s,a),0) or j
    assert int(suras[s-1]['start'])+a==len(docs)+1 and ar.strip()
    vs=[t[s-1]['verses'][a-1] for t in tr]
    assert all(t[s-1]['id']==s for t in tr) and all(v['id']==a and v['translation'].strip() for v in vs)
    texts=[v['translation'] for v in vs]
    # This source drops the first of the letters that open 12 surahs: "L. M" for "A. L. M".
    if texts[4].startswith('L. '): texts[4]='A. '+texts[4]
    docs.append(fold(' '.join([ar]+texts+[extra[s,a][0]])))
    con.execute("insert into verse values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",(len(docs),s,a,j,ar,*texts,vs[2].get('footnotes') or '',vs[5].get('footnotes') or '',*extra[s,a]))
assert len(docs)==6236 and j==30
# Keep the legacy names table compatible; the app reads the corrected text assets directly.
for i,line in enumerate((assets/'asma.tsv').read_text(encoding='utf8').splitlines(),1):
    ar,latin,meaning,urdu=line.split('|')
    con.execute('insert into names values(?,?,?,?)',(i,ar,latin,meaning))
assert con.execute('select count(*) from names').fetchone()[0]==99
had='https://raw.githubusercontent.com/fawazahmed0/hadith-api/1/'
(licenses/'hadith.txt').write_bytes(fetch('hlic',had+'LICENSE'))
# Letters the source lost and markup it left behind. Each correction cites a published copy.
fixes={}
for c in json.loads((assets/'hadith-corrections.json').read_text(encoding='utf8'))['corrections']:
    assert c['source'] and c['find'] not in c['replace'],c  # the app may apply it again
    fixes.setdefault((c['book'],c['num']),[]).append(c)
damage=re.compile('[\ufffc\ufffd\ue000-\uf8ff]|</?[^\\W\\d_]|br>')
for book in ['bukhari','muslim','abudawud','tirmidhi','nasai','ibnmajah','nawawi']:
    def read(lang):
        file=lang+'-'+book+'.json'
        return data(file,had+'editions/'+file)
    en=read('eng')
    def bynum(lang):
        return {h['hadithnumber']:h['text'] for h in read(lang)['hadiths']}
    ara=bynum('ara')
    urd={} if book=='nawawi' else bynum('urd')
    for h in en['hadiths']:
        num=h['hadithnumber']
        section=en['metadata']['sections'].get(str(h['reference']['book']),"")
        ar=ara.get(num,'')
        eng=h['text']
        ur=urd.get(num,'')
        if not (ar or eng or ur):continue
        row={'ar':ar,'en':eng,'ur':ur}
        for c in fixes.pop((book,str(num)),[]):
            # Stop if the source has changed, so that the correction is reviewed again.
            assert c['find'] in row[c['field']],(book,num,c['find'])
            row[c['field']]=row[c['field']].replace(c['find'],c['replace'])
        ar,eng,ur=row['ar'],row['en'],row['ur']
        assert not damage.search('\n'.join([section,ar,eng,ur])),(book,num)
        grades='\n'.join(g["name"]+' · '+g["grade"] for g in h['grades'])
        docs.append(fold(' '.join([ar,eng,ur])))
        con.execute("insert into hadith values(?,?,?,?,?,?,?,?)",(len(docs),book,str(num),section,ar,eng,ur,grades))
    print(book,len(docs),flush=True)
con.commit()
assert not fixes,fixes.keys()
# Keep numeric bookmark and posting IDs stable for this edition.
assert len(docs)==40630 and len(docs)<65536
# TF-IDF postings alongside a compact multilingual latent semantic model.
# Train on parallel texts so words in different languages can share a topic.
analyzer=TfidfVectorizer(token_pattern=r'(?u)\b[^\W\d_]{2,}\b',sublinear_tf=True,
                         max_df=0.38,max_features=125000,dtype=np.float32)
x=analyzer.fit_transform(docs)
print(x.shape,x.nnz,flush=True)
svd=TruncatedSVD(n_components=64,n_iter=6,random_state=42)
vectors=normalize(svd.fit_transform(x))
def quantize(m):
    return np.rint(m*127).astype(np.int8).tobytes()
con.execute("insert into model values(1,?)",(quantize(vectors),))
terms=normalize(svd.components_.T.copy())
xt=x.tocsc()
for i,word in enumerate(analyzer.get_feature_names_out()):
    first,end=xt.indptr[i:i+2]
    p=np.empty((end-first,2),dtype='<u2')
    p[:,0]=xt.indices[first:end]+1
    p[:,1]=np.rint(xt.data[first:end]*65535)
    con.execute('insert into terms values(?,?,?,?)',(str(word),float(analyzer.idf_[i]),p.tobytes(),quantize(terms[i])))
con.commit()
assert con.execute("pragma integrity_check").fetchone()[0]=='ok'
con.close()
with db.open('rb') as f, gzip.GzipFile(str(assets/'deen.pack'),mode='wb',compresslevel=6,mtime=0) as g:
    shutil.copyfileobj(f,g)
(licenses/'library-sources.json').write_text(json.dumps(sources,indent=2),encoding='utf8')
print('Complete',len(docs),(assets/'deen.pack').stat().st_size)
