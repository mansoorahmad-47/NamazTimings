"""Build the page layouts of the printed Quran. Run at the project root with Python 3.11+, no packages,
after build_library.py and build_indopak.py:

    python tools/build_pages.py

IndoPak pages follow the 15-line Quran printed by Qudratullah Company, Lahore: the same 610 pages, lines and
Para starts. Madinah pages begin where the 604 pages of the Madinah Mushaf do. The IndoPak layout was made by
QUL, https://qul.tarteel.ai/, and is read from Quran.com. The build stops if a word, line or page doesn't fit.

Every line was compared with the scans of that print which QUL shows beside its layout. Lines that broke at another
word than in print are corrected below. One can't be: on page 234 of the layout the print breaks inside the word that
opens the fourth line, after its first letters.
Sources are cached under build/pages for inspection.
"""
import collections, concurrent.futures, hashlib, json, pathlib, re, time, unicodedata, urllib.request, xml.etree.ElementTree as ET

API = ('https://api.quran.com/api/qdc/verses/by_chapter/%d?words=true&mushaf=6&per_page=300'
       '&word_fields=text_qpc_nastaleeq_hafs,line_number,page_number')
JUZ = 'https://api.quran.com/api/qdc/verses/by_juz/%d?mushaf=6&per_page=1'
MADINAH = 'https://api.quran.com/api/v4/verses/by_chapter/%d?per_page=300'
TANZIL = 'https://tanzil.net/res/text/metadata/quran-data.xml'
LINES = 15
# Page and line of QUL's layout: how many words the line has too few. Below zero, its last words belong to the next line.
MISPLACED = {
    (27, 8): -1, (123, 6): 1, (136, 14): -1, (162, 9): -1, (213, 4): 3, (216, 7): -1, (279, 12): -1, (303, 1): 1,
    (436, 4): 2, (446, 8): 4, (457, 14): 1, (460, 14): -1, (478, 3): 2, (528, 1): 1, (535, 13): 1, (546, 1): -1,
    (559, 9): -1, (569, 14): -1, (583, 1): 2, (595, 12): -1, (604, 4): 3,
}
# The result that was compared with the scans. If a source changes, compare again before replacing this.
COMPARED = 'b0cdb984702a6b916adb2f3893ab387cc0742020931fce201ed053f847761daa'

cache = pathlib.Path('build/pages')
cache.mkdir(parents=True, exist_ok=True)

def fetch(name, url):
    file = cache / name
    if not file.exists():
        for attempt in range(4):
            try:
                request = urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0'})
                with urllib.request.urlopen(request, timeout=12) as r:
                    file.write_bytes(r.read())
                break
            except OSError:
                if attempt == 3: raise
                time.sleep(1)
    return file.read_bytes()

jobs = [(f'{s}.json', API % s) for s in range(1, 115)] + [(f'madinah-{s}.json', MADINAH % s) for s in range(1, 115)]
jobs += [(f'juz-{j}.json', JUZ % j) for j in range(1, 31)] + [('quran-data.xml', TANZIL)]
with concurrent.futures.ThreadPoolExecutor(8) as pool:
    source = dict(zip([name for name, _ in jobs], pool.map(lambda job: fetch(*job), jobs)))
verses = lambda name: json.loads(source[name])['verses']

# Our own text decides what a word is: whatever stands between two spaces, except for a sign without a letter,
# which belongs to the word before it. The ayah's number counts as a word. PrintedPages.words does the same.
def split(text):
    words = []
    for w in text.split(' '):
        if words and all(unicodedata.category(c) == 'Mn' for c in w): words[-1] += ' ' + w
        else: words.append(w)
    return words
assets = pathlib.Path('app/src/main/assets')
ours = [line.split('|') for line in (assets / 'quran-indopak.txt').read_text('utf8').splitlines() if line[:1].isdigit()]
ids = {f'{s}:{a}': i for i, (s, a, _) in enumerate(ours, 1)}
assert len(ids) == 6236

letters = lambda t: re.sub(r'\s', '', t)
pages = collections.defaultdict(lambda: collections.defaultdict(list))
for surah in range(1, 115):
    for v in verses(f'{surah}.json'):
        i = ids[v['verse_key']]
        text = split(ours[i - 1][2])
        placed, at = [], 0
        for w in v['words']:
            # Several of our words can share one of theirs: both halves of 37:130, and a sign set apart from its word.
            want, have = letters(w['text_qpc_nastaleeq_hafs']), ''
            while len(have) < len(want):
                have += letters(text[at])
                placed.append((w['page_number'], w['line_number']))
                at += 1
            assert have == want, f'{v["verse_key"]} is worded differently'
        # The print never parts an ayah's number from its last word. Quran.com does in 19:30 and 40:41,
        # and gives the number of 2:181 no place at all.
        assert at == len(text) or at == len(text) - 1 and v['verse_key'] == '2:181', v['verse_key']
        placed = placed[:len(text) - 1] + [placed[len(text) - 2]]
        # A surah always starts a new line. Quran.com writes 15:1 on the last line of the surah before.
        if ours[i - 1][1] == '1' and pages[placed[0][0]].get(placed[0][1]):
            assert v['verse_key'] == '15:1'
            placed = [(page, line + 1) for page, line in placed]
        for page, line in placed:
            pages[page][line].append(i)

assert list(pages) == list(range(1, 611))
first, rows, last = [], [], 0
for number, lines in pages.items():
    assert list(lines) == sorted(lines)
    on_page = [i for line in lines.values() for i in line]
    # A page starts with the ayah after the last one of the page before, so no ayah is ever cut.
    assert on_page == sorted(on_page) and on_page[0] == last + 1 and set(on_page) == set(range(last + 1, on_page[-1] + 1)), number
    last = on_page[-1]
    # A surah's name takes a line of its own, and so does its Bismillah.
    opened = [ours[i - 1][0] for i in dict.fromkeys(on_page) if ours[i - 1][1] == '1']
    for surah in opened:
        assert any(ours[line[0] - 1][:2] == [surah, '1'] and line[0] not in before for before, line in
                   zip([[]] + list(lines.values()), lines.values())), f'Surah {surah} starts inside a line'
    height = len(lines) + sum(1 if s in ('1', '9') else 2 for s in opened)
    # Ornaments fill most of the first two pages, and a prayer ends the last one.
    assert height == (LINES if 2 < number < 610 else {1: 8, 2: 8, 610: 10}[number]), (number, height)
    counts, heading, begun = [], {}, set()
    for line in lines.values():
        if ours[line[0] - 1][1] == '1' and line[0] not in begun:
            heading[len(counts)] = 1 if ours[line[0] - 1][0] in ('1', '9') else 2
        counts.append(len(line))
        begun.update(line)
    for (page, line), words in MISPLACED.items():
        if page == number:
            at = next(i for i in range(len(counts)) if i + 1 + sum(h for k, h in heading.items() if k <= i) == line)
            counts[at] += words
            counts[at + 1] -= words
    first.append(on_page[0])
    rows.append(counts)
assert last == 6236

paras = [ids[verses(f'juz-{j}.json')[0]['verse_key']] for j in range(1, 31)]
assert set(paras) <= set(first), 'Every Para starts a page'

madinah = {}
for surah in range(1, 115):
    for v in verses(f'madinah-{surah}.json'):
        madinah.setdefault(v['page_number'], ids[v['verse_key']])
assert list(madinah) == list(range(1, 605))
tanzil = ET.fromstring(source['quran-data.xml'])
assert list(madinah.values()) == [ids[f"{p.get('sura')}:{p.get('aya')}"] for p in tanzil.iterfind('pages/page')], 'Tanzil has other pages'
theirs = [ids[f"{j.get('sura')}:{j.get('aya')}"] for j in tanzil.iterfind('juzs/juz')]
key = lambda i: ':'.join(ours[i - 1][:2])
print('Para starts, Madinah and IndoPak:', {n: (key(a), key(b)) for n, (a, b) in enumerate(zip(theirs, paras), 1) if a != b})

notice = """# Where the pages of the printed Quran begin and end. Built and checked by tools/build_pages.py.
# madinah: the first ayah of each of the 604 pages of the Madinah Mushaf, counted from 1 to 6236.
# paras: the first ayah of each Para in IndoPak prints.
# The other rows are the 610 pages of the 15-line Quran printed by Qudratullah Company, Lahore: the first ayah,
# then how many words each line holds. Lines for a surah's name and Bismillah aren't counted.
# That layout is by QUL (Quranic Universal Library), https://qul.tarteel.ai/, CC BY 4.0, read from Quran.com.
"""
body = f"madinah|{' '.join(map(str, madinah.values()))}\nparas|{' '.join(map(str, paras))}\n"
body += ''.join(f"{f}|{' '.join(map(str, r))}\n" for f, r in zip(first, rows))
digest = hashlib.sha256(body.encode('utf8')).hexdigest()
if digest != COMPARED:
    raise SystemExit(f'These pages were not compared with the print: {digest}')
(assets / 'quran-pages.txt').write_bytes((notice + body).encode('utf8'))
print(len(rows), 'IndoPak pages,', sum(map(len, rows)), 'lines,', sum(map(sum, rows)), 'words;', len(madinah), 'Madinah pages')
