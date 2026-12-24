/* Add waqf sign placement to Amiri Quran 1.003. Run with Node 14+, no packages:
 *
 *   node tools/build_quran_font.js AmiriQuran-1.003.ttf app/src/main/res/font/amiriquran.ttf
 *
 * The first file is the unmodified upstream font (https://github.com/aliftype/amiri),
 * also in this repo's history: git show 257c2cb:app/src/main/res/font/amiriquran.ttf
 *
 * Upstream draws U+06D6..U+06DC at one fixed height far above the letters and has no
 * anchors joining them to ordinary letters. This adds those anchors, so a sign sits just
 * above its word, clear of the harakat, and is centred on the end (left edge) of the last
 * letter as in the printed Madinah mushaf. Only the GPOS and GDEF tables change: outlines,
 * letter shapes and all other marks stay as they were.
 *
 * A sign attaches only when it directly follows its word, without the space that Tanzil
 * puts there. See QuranReading.forDisplay.
 *
 * U+06DC is also written inside two words, over the sad that is read as seen: وَيَبْصُۜطُ (2:245)
 * and بَصْۜطَةً (7:69). There it belongs to the sad and must stay where upstream puts it.
 *
 * All distances are font units (1000 = the text size).
 */
const fs = require('fs'), crypto = require('crypto');
const SOURCE_SHA256 = 'e2a47644762d16bdfb6d33e0d8db8c6ff30beae84150ef5a705316bbd829455c';

const GAP = 30;          // extra space between a letter and its sign
const MARK_GAP = 45;     // extra space between a haraka and its sign
const END = -10;         // centre of the sign, measured from where the last letter ends
const AFTER_HEH = 50;    // same for small waw, measured from its right: the end of the heh in لَهُۥ
const STEP = 20;         // letters whose signs move by nearly the same distance share a rule
const LOWEST = 831;      // keeps signs after low letters in the same row
const TALL_TOP = 640;    // outlines at least this high count as tall letters...
const TALL_RAISE = 150;  // ...and clear the tanween before them, as in حَنِيفًا
const SMALL_WAW_Y = 1110; // clears the damma before small waw, as in لَهُۥ
const SMALL_MEEM_SIDE = 200; // how far small meem stands to the left of its tanween

// Lookups in the source font. The checksum above guarantees these indices.
const SIGN_LOOKUP = 19;   // holds the signs' own anchors, but only for tatweel
const HARAKA_LOOKUP = 22; // where harakat attach to letters
const STACK_LOOKUP = 30;  // mark on mark, above the letter
const SEEN_LOOKUP = 26;   // where small seen attaches to a sad inside a word
const DAGGER_LOOKUP = 25; // where dagger alef attaches to alef maksura
const SMALL_WAW_FORMS = [110, 1276], SMALL_YEH = 111;
const MADDAH_ALEFS = [26, 432, 770, 1020, 1030, 1122]; // alone and joined to other letters
const MADDAHS = [70, 109], DAGGER_ALEF = 89, TANWEEN = [62, 63], SMALL_MEEM = 107;
const MEDIAL_SAD = 512, SMALL_SEEN = 0x6dc, DAMMA = 0x64f, SUKUN = 0x652;

const [source, target] = process.argv.slice(2);
if (!source || !target) throw new Error('Usage: node tools/build_quran_font.js <upstream.ttf> <output.ttf>');
const font = fs.readFileSync(source);
if (crypto.createHash('sha256').update(font).digest('hex') !== SOURCE_SHA256)
  throw new Error('Expected the unmodified Amiri Quran 1.003 font: ' + source);

const u16 = o => font.readUInt16BE(o), i16 = o => font.readInt16BE(o), u32 = o => font.readUInt32BE(o);
const range = n => [...Array(n).keys()];
const words = values => {
  const out = Buffer.alloc(values.length * 2);
  values.forEach((v, i) => out.writeUInt16BE(v & 0xffff, 2 * i));
  return out;
};
const padded = b => Buffer.concat([b, Buffer.alloc((4 - b.length % 4) % 4)]);

const tables = {};
for (const i of range(u16(4))) {
  const o = 12 + 16 * i;
  tables[font.toString('latin1', o, o + 4)] = { at: u32(o + 8), size: u32(o + 12) };
}
const table = tag => Buffer.from(font.slice(tables[tag].at, tables[tag].at + tables[tag].size));

function coverage(o) {
  if (u16(o) === 1) return range(u16(o + 2)).map(i => u16(o + 4 + 2 * i));
  return range(u16(o + 2)).flatMap(i => {
    const r = o + 4 + 6 * i, first = u16(r);
    return range(u16(r + 2) - first + 1).map(k => first + k);
  });
}
function glyphClasses(o) {
  const out = {};
  if (u16(o) === 1) range(u16(o + 4)).forEach(i => { out[u16(o + 2) + i] = u16(o + 6 + 2 * i); });
  else range(u16(o + 2)).forEach(i => {
    const r = o + 4 + 6 * i;
    for (let g = u16(r); g <= u16(r + 2); g++) out[g] = u16(r + 4);
  });
  return out;
}
function glyphFor(code) {
  const cmap = tables.cmap.at;
  for (const i of range(u16(cmap + 2))) {
    const s = cmap + u32(cmap + 8 + 8 * i);
    if (u16(s) !== 4) continue;
    const n = u16(s + 6) / 2;
    for (const k of range(n)) {
      const start = u16(s + 16 + 2 * n + 2 * k), delta = u16(s + 16 + 4 * n + 2 * k);
      if (code < start || code > u16(s + 14 + 2 * k)) continue;
      const at = s + 16 + 6 * n + 2 * k, offset = u16(at);
      return ((offset ? u16(at + offset + 2 * (code - start)) : code) + delta) & 0xffff;
    }
  }
  throw new Error('No glyph for U+' + code.toString(16));
}
function bounds(glyph) {
  const long = u16(tables.head.at + 50), loca = tables.loca.at;
  const at = g => long ? u32(loca + 4 * g) : 2 * u16(loca + 2 * g);
  if (at(glyph) === at(glyph + 1)) return null;
  const o = tables.glyf.at + at(glyph);
  return { left: i16(o + 2), bottom: i16(o + 4), right: i16(o + 6), top: i16(o + 8) };
}
const anchor = o => ({ x: i16(o + 2), y: i16(o + 4) });

const gpos = tables.GPOS.at, lookupList = gpos + u16(gpos + 8), lookupCount = u16(lookupList);
function lookup(index) {
  const o = lookupList + u16(lookupList + 2 + 2 * index), flag = u16(o + 2);
  if (u16(o + 4) !== 1) throw new Error('Unexpected subtables in lookup ' + index);
  const sub = o + u16(o + 6);
  return { type: u16(o), flag, filter: flag & 16 ? u16(o + 8) : 0, sub,
    marks: coverage(sub + u16(sub + 2)), bases: coverage(sub + u16(sub + 4)),
    markArray: sub + u16(sub + 8), baseArray: sub + u16(sub + 10) };
}
const signLookup = lookup(SIGN_LOOKUP), harakaLookup = lookup(HARAKA_LOOKUP), stackLookup = lookup(STACK_LOOKUP);
const seenLookup = lookup(SEEN_LOOKUP);

const signs = range(7).map(i => glyphFor(0x6d6 + i)).sort((a, b) => a - b).map(glyph => {
  const o = signLookup.markArray, a = anchor(o + u16(o + 4 + 4 * signLookup.marks.indexOf(glyph)));
  const box = bounds(glyph);
  return { glyph, x: Math.round((box.left + box.right) / 2), y: a.y };
});

// A sign first goes where a haraka would, then moves by `shift` to the end of the letter.
// The second step is separate because a sign above a haraka cannot see the letter below it.
const letters = harakaLookup.bases.map((glyph, i) => {
  const o = harakaLookup.baseArray, a = anchor(o + u16(o + 2 + 2 * i)), box = bounds(glyph);
  const smallWaw = SMALL_WAW_FORMS.includes(glyph), end = smallWaw ? box.right + AFTER_HEH : END;
  const shift = STEP * Math.round((end - a.x) / STEP);
  if (smallWaw) return { glyph, x: a.x, y: SMALL_WAW_Y, shift };
  const raise = box.top >= TALL_TOP ? TALL_RAISE : 0;
  return { glyph, x: a.x, y: Math.max(a.y + GAP, LOWEST) + raise, shift };
}).filter(l => !signLookup.bases.includes(l.glyph) && l.glyph !== MEDIAL_SAD)
  // The font draws alef with maddah as one shape, which takes no harakat but does take signs.
  .concat(MADDAH_ALEFS.map(glyph => ({ glyph, x: END, y: bounds(glyph).top + MARK_GAP, shift: 0 })))
  .sort((a, b) => a.glyph - b.glyph);

const classes = glyphClasses(tables.GDEF.at + u16(tables.GDEF.at + 4));
const harakat = range(u16(tables.maxp.at + 4)).filter(g => classes[g] === 3)
  .map(glyph => ({ glyph, box: bounds(glyph) })).filter(m => m.box && m.box.bottom > 400)
  .map(({ glyph, box }) => {
    const o = harakaLookup.markArray, i = harakaLookup.marks.indexOf(glyph);
    const x = i < 0 ? Math.round((box.left + box.right) / 2) : anchor(o + u16(o + 4 + 4 * i)).x;
    return { glyph, x, y: box.top + MARK_GAP };
  });

const markSets = tables.GDEF.at + u16(tables.GDEF.at + 12);
const signOnlySet = u16(markSets + 2); // the number of the set that buildGdef adds
const coverageTable = glyphs => words([1, glyphs.length, ...glyphs]);
const anchors = points => points.flatMap(p => [1, p.x, p.y]);
/** MarkBasePos and MarkMarkPos share this layout when there is a single mark class. */
function attachment(targets) {
  const signHeader = 2 + 4 * signs.length, targetHeader = 2 + 2 * targets.length;
  const parts = [
    coverageTable(signs.map(s => s.glyph)),
    coverageTable(targets.map(t => t.glyph)),
    words([signs.length, ...signs.flatMap((_, i) => [0, signHeader + 6 * i]), ...anchors(signs)]),
    words([targets.length, ...targets.map((_, i) => targetHeader + 6 * i), ...anchors(targets)])
  ];
  const at = [12];
  parts.forEach(p => at.push(at[at.length - 1] + p.length));
  return Buffer.concat([words([1, at[0], at[1], 1, at[2], at[3]]), ...parts]);
}

/** Where a sign above `mark` lands on each letter that the given lookup joins the mark to. */
function signAbove(mark, l) {
  const m = l.markArray, own = anchor(m + u16(m + 4 + 4 * l.marks.indexOf(mark)));
  const target = harakat.find(h => h.glyph === mark);
  return new Map(l.bases.map((glyph, i) => {
    const a = anchor(l.baseArray + u16(l.baseArray + 2 + 2 * i));
    return [glyph, { x: a.x - own.x + target.x, y: a.y - own.y + target.y }];
  }));
}

/** Marks that hang low or to one side would take the sign with them. These rules bring it back. */
function corrections() {
  const onSmall = signAbove(MADDAHS[0], harakaLookup), onDagger = signAbove(DAGGER_ALEF, lookup(DAGGER_LOOKUP));
  const letter = glyph => letters.find(l => l.glyph === glyph), rules = [], groups = {};
  // Small seen over a sad follows its haraka like any sign, so return it to its place on the sad.
  const seen = signs.find(s => s.glyph === glyphFor(SMALL_SEEN)), m = seenLookup.markArray, b = seenLookup.baseArray;
  const own = anchor(m + u16(m + 4 + 4 * seenLookup.marks.indexOf(seen.glyph)));
  const sad = anchor(b + u16(b + 2 + 2 * seenLookup.bases.indexOf(MEDIAL_SAD)));
  for (const haraka of [DAMMA, SUKUN].map(glyphFor)) {
    const sign = signAbove(haraka, harakaLookup).get(MEDIAL_SAD);
    rules.push({ before: [[haraka], [MEDIAL_SAD]], x: sad.x - own.x + seen.x - sign.x, y: sad.y - own.y + seen.y - sign.y });
  }
  for (const glyph of [...SMALL_WAW_FORMS, SMALL_YEH])
    rules.push({ before: [MADDAHS, [glyph]], x: 0, y: letter(glyph).y - onSmall.get(glyph).y });
  for (const [glyph, sign] of onDagger) {
    const l = letter(glyph);
    if (l && sign.y < LOWEST) (groups[[l.x - sign.x, l.y - sign.y]] = groups[[l.x - sign.x, l.y - sign.y]] || []).push(glyph);
  }
  for (const [move, glyphs] of Object.entries(groups)) {
    const [x, y] = move.split(',').map(Number);
    rules.push({ before: [[DAGGER_ALEF], glyphs], x, y });
  }
  rules.push({ before: [[SMALL_MEEM], TANWEEN, letters.map(l => l.glyph)], x: SMALL_MEEM_SIDE, y: 0 });
  return rules;
}

/** The new lookups. The first RUN of them go in a feature; those apply the others, which move signs. */
const RUN = 2;
function newLookups() {
  const first = lookupCount + RUN, rules = corrections();
  const shifts = [...new Set(letters.map(l => l.shift))].sort((a, b) => a - b);
  const classTable = pairs => words([2, pairs.length, ...pairs.flatMap(([glyph, value]) => [glyph, glyph, value])]);
  const signCoverage = coverageTable(signs.map(s => s.glyph));
  const RULE = 14, ruleSet = words([shifts.length, ...shifts.map((_, i) => 2 + 2 * shifts.length + RULE * i),
    // One letter before, the sign itself, nothing after, then apply that letter's distance.
    ...shifts.flatMap((_, i) => [1, i + 1, 1, 0, 1, 0, first + i])]);
  const parts = [signCoverage,
    classTable(letters.map(l => [l.glyph, shifts.indexOf(l.shift) + 1]).sort((a, b) => a[0] - b[0])),
    classTable(signs.map(s => [s.glyph, 1])), classTable([]), ruleSet];
  const at = [16];
  parts.forEach(p => at.push(at[at.length - 1] + p.length));
  // The filter set holds only the signs, so harakat between letter and sign are skipped.
  const choose = Buffer.concat([words([8, 16, 1, 10, signOnlySet]),
    words([2, at[0], at[1], at[2], at[3], 2, 0, at[4]]), ...parts]);
  // This lookup has no filter because its rules must see the marks before the sign.
  const subtables = rules.map(({ before }, i) => {
    const covers = [...before.map(coverageTable), signCoverage], at = [2 * (before.length + 8)];
    covers.forEach(c => at.push(at[at.length - 1] + c.length));
    return Buffer.concat([words([3, before.length, ...at.slice(0, before.length), 1, at[before.length],
      0, 1, 0, first + shifts.length + i]), ...covers]);
  });
  let next = 6 + 2 * rules.length;
  const starts = subtables.map(t => (next += t.length) - t.length);
  const correct = Buffer.concat([words([8, 0, rules.length, ...starts]), ...subtables]);
  const move = (x, y) => Buffer.concat([words([1, 0, 1, 8, 1, 10, 3, x, y]), signCoverage]);
  return [choose, correct, ...shifts.map(x => move(x, 0)), ...rules.map(r => move(r.x, r.y))];
}

/** Give two lookups a second subtable, then add the new lookups to the `mkmk` feature. */
function buildGpos() {
  const old = table('GPOS'), list = lookupList - gpos, bodyAt = list + 2 + 2 * lookupCount;
  const added = newLookups(), run = words(range(RUN).map(i => lookupCount + i)), RECORD = 28, records = 2 * RECORD;
  const onLetters = attachment(letters), onHarakat = attachment(harakat);
  const pad = old.length % 2, newList = list + run.length, newBodyAt = bodyAt + run.length + 2 * added.length;
  const moved = newBodyAt + records - bodyAt, end = old.length + moved + pad;

  const features = old.readUInt16BE(6), head = Buffer.from(old.slice(0, list));
  const entry = range(old.readUInt16BE(features)).map(i => features + 2 + 6 * i);
  const mkmk = entry.filter(o => old.toString('latin1', o, o + 4) === 'mkmk');
  if (mkmk.length !== 1 || features > list) throw new Error('Unexpected feature list');
  const feature = old.readUInt16BE(mkmk[0] + 4), count = old.readUInt16BE(features + feature + 2);
  const insertAt = features + feature + 4 + 2 * count;
  head.writeUInt16BE(count + RUN, features + feature + 2);
  entry.filter(o => old.readUInt16BE(o + 4) > feature).forEach(o => head.writeUInt16BE(old.readUInt16BE(o + 4) + run.length, o + 4));
  head.writeUInt16BE(newList, 8);

  const record = (index, l, extra) => {
    const out = Buffer.alloc(RECORD), at = newBodyAt + index * RECORD;
    [9, l.flag, 2, 12, 20, l.filter].forEach((v, i) => out.writeUInt16BE(v, 2 * i));
    [l.sub - gpos + moved, extra].forEach((offset, i) => {
      out.writeUInt16BE(1, 12 + 8 * i);
      out.writeUInt16BE(l.type, 14 + 8 * i);
      out.writeUInt32BE(offset - (at + 12 + 8 * i), 16 + 8 * i);
    });
    return out;
  };
  const rebuilt = { [SIGN_LOOKUP]: newBodyAt - newList, [STACK_LOOKUP]: newBodyAt - newList + RECORD };
  const offsets = range(lookupCount).map(i => rebuilt[i] || old.readUInt16BE(list + 2 + 2 * i) + moved - run.length);
  let at = end + onLetters.length + onHarakat.length - newList;
  added.forEach(l => { offsets.push(at); at += l.length; });
  if (at > 0xffff) throw new Error('Lookup offsets no longer fit');
  return Buffer.concat([head.slice(0, insertAt), run, head.slice(insertAt),
    words([offsets.length, ...offsets]), record(0, signLookup, end), record(1, stackLookup, end + onLetters.length),
    old.slice(bodyAt), Buffer.alloc(pad), onLetters, onHarakat, ...added]);
}

/** Let the mark-on-mark lookup see the signs and every haraka above a letter, and add a signs-only set. */
function buildGdef() {
  const old = table('GDEF'), at = markSets;
  const sets = range(u16(at + 2)).map(i => coverage(at + u32(at + 4 + 4 * i)));
  sets[stackLookup.filter] = [...new Set([...sets[stackLookup.filter], ...harakat.map(m => m.glyph)])].sort((a, b) => a - b);
  sets.push(signs.map(s => s.glyph));
  const header = Buffer.alloc(4 + 4 * sets.length), body = sets.map(coverageTable);
  header.writeUInt16BE(1, 0);
  header.writeUInt16BE(sets.length, 2);
  let offset = header.length;
  body.forEach((b, i) => { header.writeUInt32BE(offset, 4 + 4 * i); offset += b.length; });
  const pad = old.length % 2;
  old.writeUInt16BE(old.length + pad, 12);
  return Buffer.concat([old, Buffer.alloc(pad), header, ...body]);
}

const checksum = b => {
  let sum = 0;
  for (let i = 0, p = padded(b); i < p.length; i += 4) sum = (sum + p.readUInt32BE(i)) >>> 0;
  return sum;
};
const replaced = { GPOS: buildGpos(), GDEF: buildGdef() };
const tags = Object.keys(tables).sort(), header = Buffer.alloc(12 + 16 * tags.length), body = [];
font.copy(header, 0, 0, 12);
let offset = header.length, headAt = 0;
tags.forEach((tag, i) => {
  const data = replaced[tag] || table(tag), o = 12 + 16 * i;
  if (tag === 'head') { data.writeUInt32BE(0, 8); headAt = offset; }
  header.write(tag, o, 'latin1');
  header.writeUInt32BE(checksum(data), o + 4);
  header.writeUInt32BE(offset, o + 8);
  header.writeUInt32BE(data.length, o + 12);
  body.push(padded(data));
  offset += body[i].length;
});
const out = Buffer.concat([header, ...body]);
out.writeUInt32BE((0xb1b0afba - checksum(out)) >>> 0, headAt + 8);
fs.writeFileSync(target, out);
console.log(`${target}: ${letters.length} letter shapes, ${harakat.length} harakat, ${out.length} bytes`);
