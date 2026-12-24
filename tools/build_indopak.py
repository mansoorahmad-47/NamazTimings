"""Build the IndoPak Quran text. Run at the project root with Python 3.11+, no packages:

    python tools/build_indopak.py

The text and its font, KFGQPC Nastaleeq, are the King Fahd Complex's own "HafsNastaleeq Ver10"
release. The Complex's document gives every letter and sign. Quran.com publishes the same text
with a few spaces between words corrected, so the spacing comes from there. The build stops if
the two differ in anything but spaces, and never changes a letter or a sign itself.
Sources are cached under build/indopak for inspection.
"""
import hashlib, html, json, pathlib, re, urllib.request, zipfile

MIRROR = 'https://raw.githubusercontent.com/nuqayah/qpc-fonts/8a4f39d563/text-mushafs/HafsNastaleeq%20Ver10/HafsNastaleeq%20Ver10'
DOCUMENT = 'c6425465dfb66d5591f5a3dd92af3492859f4b4206f5de2d91b69adc572390ca'
FONT = '166b6dd86d76832ccef684a42ec6b0645ad6cc9b78f6041772ea3412138d2a69'
API = 'https://api.quran.com/api/v4/verses/by_chapter/%d?fields=text_qpc_nastaleeq_hafs&per_page=300'
SMALL_MEEM = '\u06E3'

cache = pathlib.Path('build/indopak')
cache.mkdir(parents=True, exist_ok=True)

def fetch(name, url, sha256=None):
    file = cache / name
    if not file.exists():
        request = urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0'})
        with urllib.request.urlopen(request, timeout=60) as r:
            file.write_bytes(r.read())
    b = file.read_bytes()
    if sha256 and hashlib.sha256(b).hexdigest() != sha256:
        raise SystemExit(f'{file} is not the expected release')
    return b

fetch('HafsNastaleeq.docx', MIRROR + '.docx', DOCUMENT)
font = fetch('HafsNastaleeq.otf', MIRROR + '.otf', FONT)
with zipfile.ZipFile(cache / 'HafsNastaleeq.docx') as z:
    xml = z.read('word/document.xml').decode('utf8')
original = ''.join(html.unescape(t) for t in re.findall(r'<w:t(?: [^>]*)?>([^<]*)</w:t>', xml))

ayahs = []
for surah in range(1, 115):
    for v in json.loads(fetch(f'{surah}.json', API % surah))['verses']:
        s, a = map(int, v['verse_key'].split(':'))
        text = ' '.join(v['text_qpc_nastaleeq_hafs'].split())
        number = ''.join(chr(0x660 + int(d)) for d in str(a))
        words, sign = re.fullmatch(r'([^\u0660-\u0669]+) (?:[\u0660-\u0669]+)([^\u0660-\u0669 ]*)', text).groups()
        assert s == surah and f' {number}{sign}' == text[len(words):], v['verse_key']
        ayahs.append((s, a, text))
assert len(ayahs) == 6236

# The original writes a small meem that belongs to the last word after the ayah's number in two places.
letters = lambda t: re.sub(r'\s', '', t)
original, at = letters(original), 0
bismillah = letters(re.match(r'[^\u0660-\u0669]+', ayahs[0][2])[0])
for s, a, text in ayahs:
    want = letters(text)
    found = original.find(want, at)
    if not 0 <= found - at < 400:
        want = re.sub(SMALL_MEEM + r'([\u0660-\u0669]+\D?)$', r'\1' + SMALL_MEEM, want)
        found = original.find(want, at)
    assert 0 <= found - at < 400, f'{s}:{a} differs from the original document'
    if a == 1 and s not in (1, 9):
        assert original[at:found].removesuffix('\u0600').endswith(bismillah), f'No Bismillah before {s}'
    else:
        assert a == 1 or found == at, f'Unexpected text before {s}:{a}'
    at = found + len(want)
assert at == len(original)

assets = pathlib.Path('app/src/main/assets')
body = ''.join(f'{s}|{a}|{t}\n' for s, a, t in ayahs)
notice = """# Quran text in the IndoPak script, reading of Hafs from Asim
# King Fahd Glorious Quran Printing Complex, HafsNastaleeq Ver10: https://qurancomplex.gov.sa/
# Word spacing and the small meem that ends 4:157 and 80:14 as on Quran.com. Built and checked by tools/build_indopak.py.
# Do not change this text. It needs the KFGQPC Nastaleeq font: most signs have no standard code.
"""
(assets / 'quran-indopak.txt').write_bytes((notice + body).encode('utf8'))
pathlib.Path('app/src/main/res/font/kfgqpc_nastaleeq.ttf').write_bytes(font)
print(len(ayahs), 'ayahs, SHA-256', hashlib.sha256(body.encode('utf8')).hexdigest())
