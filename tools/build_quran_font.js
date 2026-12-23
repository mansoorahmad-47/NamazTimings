/* Add waqf sign placement to Amiri Quran 1.003. Run with Node 14+, no packages:
 *
 *   node tools/build_quran_font.js AmiriQuran-1.003.ttf app/src/main/res/font/amiriquran.ttf
 *
 * The first file is the unmodified upstream font (https://github.com/aliftype/amiri),
 * also in this repo's history: git show 257c2cb:app/src/main/res/font/amiriquran.ttf
 *
 * Upstream draws U+06D6..U+06DC at one fixed height far above the letters and has no
 * anchors joining them to ordinary letters. This adds those anchors, so a sign sits just
 * above the last letter of its word, or above that letter's harakat. Only the GPOS and
 * GDEF tables change: outlines, letter shapes and all other marks stay as they were.
 *
 * A sign attaches only when it directly follows its word, without the space that Tanzil
 * puts there. See QuranReading.forDisplay.
 *
 * All distances are font units (1000 = the text size).
 */
const fs = require('fs'), crypto = require('crypto');
const SOURCE_SHA256 = 'e2a47644762d16bdfb6d33e0d8db8c6ff30beae84150ef5a705316bbd829455c';

const GAP = 30;          // extra space between a letter and its sign
const MARK_GAP = 45;     // extra space between a haraka and its sign
const SHIFT_LEFT = 120;  // moves wide signs off the previous letter, over the word space
const LOWEST = 831;      // keeps signs after low letters in the same row
const TALL_TOP = 640;    // outlines at least this high count as tall letters...
const TALL_RAISE = 120;  // ...and clear the tanween before them, as in حَنِيفًا
const SMALL_WAW_Y = 1110; // clears the damma before small waw, as in لَهُۥ

// Lookups in the source font. The checksum above guarantees these indices.
const SIGN_LOOKUP = 19;   // holds the signs' own anchors, but only for tatweel
const HARAKA_LOOKUP = 22; // where harakat attach to letters
const STACK_LOOKUP = 30;  // mark on mark, above the letter
const SMALL_WAW_FORMS = [110, 1276];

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

const signs = range(7).map(i => glyphFor(0x6d6 + i)).sort((a, b) => a - b).map(glyph => {
  const o = signLookup.markArray, a = anchor(o + u16(o + 4 + 4 * signLookup.marks.indexOf(glyph)));
  return { glyph, x: a.x + SHIFT_LEFT, y: a.y };
});

const letters = harakaLookup.bases.map((glyph, i) => {
  const o = harakaLookup.baseArray, a = anchor(o + u16(o + 2 + 2 * i)), box = bounds(glyph);
  if (SMALL_WAW_FORMS.includes(glyph)) return { glyph, x: a.x, y: SMALL_WAW_Y };
  const raise = box && box.top >= TALL_TOP ? TALL_RAISE : 0;
  return { glyph, x: a.x, y: Math.max(a.y + GAP, LOWEST) + raise };
}).filter(l => !signLookup.bases.includes(l.glyph));

const classes = glyphClasses(tables.GDEF.at + u16(tables.GDEF.at + 4));
const harakat = range(u16(tables.maxp.at + 4)).filter(g => classes[g] === 3)
  .map(glyph => ({ glyph, box: bounds(glyph) })).filter(m => m.box && m.box.bottom > 400)
  .map(({ glyph, box }) => ({ glyph, x: Math.round((box.left + box.right) / 2), y: box.top + MARK_GAP }));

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

/** Give two lookups a second subtable. Lookup order and every feature stay unchanged. */
function buildGpos() {
  const old = table('GPOS'), list = lookupList - gpos, bodyAt = list + 2 + 2 * lookupCount;
  const RECORD = 28, inserted = 2 * RECORD, onLetters = attachment(letters), onHarakat = attachment(harakat);
  const pad = old.length % 2, end = old.length + inserted + pad;
  const record = (index, l, added) => {
    const out = Buffer.alloc(RECORD), at = bodyAt + index * RECORD;
    [9, l.flag, 2, 12, 20, l.filter].forEach((v, i) => out.writeUInt16BE(v, 2 * i));
    [l.sub - gpos + inserted, added].forEach((offset, i) => {
      out.writeUInt16BE(1, 12 + 8 * i);
      out.writeUInt16BE(l.type, 14 + 8 * i);
      out.writeUInt32BE(offset - (at + 12 + 8 * i), 16 + 8 * i);
    });
    return out;
  };
  const head = Buffer.from(old.slice(0, bodyAt));
  for (const i of range(lookupCount)) {
    const o = list + 2 + 2 * i, moved = { [SIGN_LOOKUP]: 0, [STACK_LOOKUP]: RECORD }[i];
    // writeUInt16BE throws if an offset no longer fits.
    head.writeUInt16BE(moved === undefined ? head.readUInt16BE(o) + inserted : bodyAt - list + moved, o);
  }
  return Buffer.concat([head, record(0, signLookup, end), record(1, stackLookup, end + onLetters.length),
    old.slice(bodyAt), Buffer.alloc(pad), onLetters, onHarakat]);
}

/** Let the mark-on-mark lookup see the signs and every haraka above a letter. */
function buildGdef() {
  const old = table('GDEF'), at = tables.GDEF.at + u16(tables.GDEF.at + 12);
  const sets = range(u16(at + 2)).map(i => coverage(at + u32(at + 4 + 4 * i)));
  sets[stackLookup.filter] = [...new Set([...sets[stackLookup.filter], ...harakat.map(m => m.glyph)])].sort((a, b) => a - b);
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
