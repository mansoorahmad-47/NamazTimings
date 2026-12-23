/* Build app/src/main/assets/recitations.bin: where each ayah begins inside full-surah recordings.
 *
 *   node tools/build_recitations.js [reciter IDs]
 *
 * Timings and audio facts come from MP3Quran and, for Abdul Basit's Murattal, Quran.com.
 * No audio ships with the app. Files with a varying bitrate are read once in full (about 1.2 GB,
 * nearly all of it Al-Juhany's), because only their frames tell which byte a moment falls on.
 * With reciter IDs it checks only those and writes nothing.
 */
const fs=require('fs'), https=require('https'), path=require('path');

const MP3='https://cdn.mp3quran.net/audio/', QURANIC='https://download.quranicaudio.com/qdc/abdul_baset/murattal/#.mp3';
// App reciter ID: MP3Quran timing ID and folder. The app's IDs are in core/QuranReading.kt.
const READS={0:[123,'mishary-alafasy/r1'],10:[53,'abdulbasit-abdulsamad/r3'],11:[51,'abdulbasit-abdulsamad/r1'],
  12:[54,'abdulrahman-sudais/r1'],13:[31,'saud-shuraim/r1'],14:[102,'maher-muaiqly/r1'],15:[118,'mahmoud-husary/r1'],
  16:[112,'muhammad-minshawi/r1'],17:[113,'muhammad-minshawi/r2'],18:[30,'saad-ghamdi/r1'],19:[62,'abdullah-juhani/r1'],
  20:[74,'ali-hudhaifi/r1'],21:[4,'abubakr-shatri/r1'],22:[60,'abdullah-basfar/r1'],23:[109,'muhammad-ayyub/r1'],
  24:[111,'muhammad-jibreel/r1'],25:[254,'badr-turki/r1'],26:[92,'yasser-dosari/r1']};
const COUNTS=[7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,98,135,112,78,118,64,77,227,93,88,69,60,34,30,
  73,54,45,83,182,88,75,85,54,53,89,59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,14,11,11,18,12,12,30,52,52,44,28,28,20,
  56,40,31,50,40,46,42,29,19,36,25,22,17,19,26,30,20,15,21,11,8,8,19,5,8,8,11,11,8,3,9,5,4,7,3,6,3,5,4,5,6];

const agent=new https.Agent({keepAlive:true,maxSockets:16});
function open(url,headers={},hops=3) {
  return new Promise((done,fail)=>{
    const request=https.get(url,{agent,timeout:30000,headers:{'User-Agent':'NamazTimings build',...headers}},reply=>{
      if(reply.statusCode>=300 && reply.statusCode<400 && hops) {
        reply.resume();
        return done(open(new URL(reply.headers.location,url).href,headers,hops-1));
      }
      if(![200,206].includes(reply.statusCode)) { reply.resume(); return fail(Error(reply.statusCode+' '+url)); }
      done(reply);
    });
    request.on('timeout',()=>request.destroy(Error('Timed out: '+url)));
    request.on('error',fail);
  });
}
async function get(url,from,until) {
  for(let attempt=1;;attempt++) try {
    const reply=await open(url,from===undefined?{}:{Range:`bytes=${from}-${until}`});
    const parts=[];
    for await(const part of reply) parts.push(part);
    return {body:Buffer.concat(parts),size:+(reply.headers['content-range']||'').split('/')[1]};
  } catch(e) {
    if(attempt===5) throw e;
    await new Promise(wait=>setTimeout(wait,1000*attempt));
  }
}

const KBPS={3:[0,32,40,48,56,64,80,96,112,128,160,192,224,256,320],2:[0,8,16,24,32,40,48,56,64,80,96,112,128,144,160]};
const HERTZ={3:[44100,48000,32000],2:[22050,24000,16000],0:[11025,12000,8000]};
/** One MP3 frame header, or null. */
function frame(b,i) {
  if(i+4>b.length || b[i]!==255 || (b[i+1]&0xe0)!==0xe0) return null;
  const version=(b[i+1]>>3)&3, layer=(b[i+1]>>1)&3, rate=b[i+2]>>4, hertz=(b[i+2]>>2)&3;
  if(version===1 || layer!==1 || rate===0 || rate===15 || hertz===3) return null;
  const kbps=KBPS[version===3?3:2][rate], hz=HERTZ[version][hertz], samples=version===3?1152:576;
  return {kbps,ms:samples/hz*1000,size:Math.floor(samples*125*kbps/hz)+((b[i+2]>>1)&1)};
}
/** Frames from the first place where four headers follow one another. */
function frames(b) {
  for(let start=0;start<b.length-4;start++) {
    let at=start, n=0;
    for(let f;n<4 && (f=frame(b,at));n++) at+=f.size;
    if(n<4) continue;
    const found=[];
    at=start;
    for(let f;(f=frame(b,at));at+=f.size) found.push({at,...f});
    return found;
  }
  throw Error('No MP3 frames');
}

/** Errors in the published timings, found by comparing each ayah's length across reciters and with its own clip. */
function corrected(id,surah,ayahs,duration) {
  // One ayah was split in two.
  if(id===13 && surah===91) ayahs.splice(13,2,[14,ayahs[13][1],ayahs[14][2]],...ayahs.splice(15).map(([,a,b])=>[15,a,b]));
  // The surah's last ayah is missing.
  if(id===20 && surah===9 && ayahs.length===128) ayahs.push([129,ayahs[127][2],Math.floor(duration)]);
  // These start 10 to 15 seconds late. They follow the ayah before them.
  if(id===24 && surah===9) for(const n of [61,103,116,118]) ayahs[n-1][1]=ayahs[n-2][2]+200;
  return ayahs;
}

async function track(id,surah) {
  // Quran.com's copy is much clearer, but its Al-Baqara breaks off about 25 ayahs after ten seconds.
  const quranic=id===10 && surah!==2;
  const pattern=quranic?QURANIC:MP3+READS[id][1]+'/###.mp3';
  const url=pattern.replace('###',String(surah).padStart(3,'0')).replace('#',surah);
  const [timing,head]=await Promise.all([get(quranic
    ? `https://api.qurancdn.com/api/qdc/audio/reciters/2/audio_files?chapter=${surah}&segments=true`
    : `https://www.mp3quran.net/api/v3/ayat_timing?surah=${surah}&read=${READS[id][0]}`),get(url,0,9)]);
  const b=head.body, size=head.size;
  const tag=b.slice(0,3).toString()==='ID3' ? 10+(b[6]<<21|b[7]<<14|b[8]<<7|b[9]) : 0;
  const middle=Math.floor((tag+size)/2);
  const [opening,sample]=await Promise.all([get(url,tag,tag+7999),get(url,middle,Math.min(size-1,middle+7999))]);
  const first=frames(opening.body);
  // An information frame carries no sound, and its seek table is for the whole file only.
  const information=/Xing|Info|VBRI/.exec(opening.body.slice(first[0].at,first[0].at+200).toString('latin1'));
  const data=tag+(information?first[1]:first[0]).at;
  const rates=new Set([...first.slice(1),...(middle>data?frames(sample.body):[])].map(f=>f.kbps));
  const steady=rates.size===1 && (!information || information[0]==='Info');
  const kbps=steady?[...rates][0]:0;

  const published=JSON.parse(timing.body);
  let scan=null;
  if(!steady) scan=await positions(url,data,size);
  const duration=steady?(size-data)*8/kbps:scan.duration;
  const raw=quranic
    ? published.audio_files[0].verse_timings.map(v=>[+v.verse_key.split(':')[1],v.timestamp_from,v.timestamp_to])
    : published.map(v=>[v.ayah,v.start_time,v.end_time]);
  // Ayah 0 is what comes before the first one: the Bismillah, or seeking refuge.
  const ayahs=corrected(id,surah,raw.filter(a=>a[0]>0),duration);

  const name=`${id} ${surah}`;
  if(ayahs.length!==COUNTS[surah-1] || ayahs.some((a,i)=>a[0]!==i+1)) throw Error(name+': expected '+COUNTS[surah-1]+' ayahs');
  // Sound begins at each published start, so cut in the pause just before it.
  const cuts=ayahs.map((a,i)=>i===0?0:Math.round(a[1]-Math.min(100,Math.max(0,a[1]-ayahs[i-1][2])/2)));
  const last=ayahs[ayahs.length-1];
  // Some recordings end in half a minute of silence.
  cuts.push(Math.floor(Math.min(duration,last[2]+1500)));
  if(cuts.some((cut,i)=>i && cut-cuts[i-1]<300)) throw Error(name+': ayahs out of order');
  if(last[2]>duration+1500) throw Error(name+': timings run past the recording');
  return {pattern,size,data,kbps,cuts,bytes:steady?null:cuts.map(scan.byteAt)};
}

/** Read a whole recording and note where every frame starts. */
async function positions(url,data,size) {
  const {body}=await get(url,data,size-1);
  const at=[], when=[];
  let time=0;
  for(let i=0;i<body.length;) {
    const f=frame(body,i);
    // Step over anything between frames, such as a tag at the end.
    if(!f) { i++; continue; }
    at.push(i); when.push(time);
    time+=f.ms; i+=f.size;
  }
  return {duration:time,byteAt(ms) {
    let low=0, high=when.length;
    while(low<high) { const middle=(low+high)>>1; if(when[middle]<ms) low=middle+1; else high=middle; }
    return data+(low<at.length?at[low]:body.length);
  }};
}

function number(out,n) {
  if(!Number.isInteger(n) || n<0) throw Error('Not a whole number: '+n);
  for(;n>127;n=Math.floor(n/128)) out.push(n%128+128);
  out.push(n);
}
/** Each value as its distance from the one before. */
function steps(out,values,from) {
  for(const value of values) { number(out,value-from); from=value; }
}

(async()=>{
  const only=process.argv.slice(2).map(Number);
  const ids=only.length?only:Object.keys(READS).map(Number);
  const file=[1];
  number(file,ids.length);
  for(const id of ids) {
    const waiting=COUNTS.map((_,i)=>i+1), tracks=[];
    await Promise.all([1,2,3,4,5,6].map(async()=>{
      for(let surah;(surah=waiting.shift());) tracks[surah-1]=await track(id,surah);
    }));
    const patterns=[...new Set(tracks.map(t=>t.pattern))], part=[];
    number(part,patterns.length);
    for(const p of patterns) { number(part,p.length); part.push(...Buffer.from(p)); }
    for(const t of tracks) {
      number(part,patterns.indexOf(t.pattern));
      number(part,t.size);
      number(part,t.data);
      number(part,t.kbps);
      number(part,t.cuts.length-1);
      steps(part,t.cuts,0);
      if(t.bytes) steps(part,t.bytes,t.data);
    }
    number(file,id);
    number(file,part.length);
    for(const byte of part) file.push(byte);
    console.log(id,READS[id][1],'·',tracks.reduce((n,t)=>n+t.cuts.length-1,0),'ayahs ·',
      tracks.filter(t=>t.bytes).length,'scanned ·',Math.round(part.length/1024)+' KB');
  }
  if(!only.length) fs.writeFileSync(path.join(__dirname,'../app/src/main/assets/recitations.bin'),Buffer.from(file));
})().catch(e=>{ console.error(e); process.exit(1); });
