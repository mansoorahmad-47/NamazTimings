"""Generate tiny single-name clips locally with Piper ar_JO-kareem-medium."""
import sys,sqlite3,subprocess,wave,os,shutil
from pathlib import Path
folder=Path("build/arabic")
sys.path.insert(0,str(folder/"py"))
from piper_tts import PiperVoice
from piper_tts.config import SynthesisConfig
assets=Path("app/src/main/assets")
dest=assets/"names"
dest.mkdir(exist_ok=True)
voice=PiperVoice.load(folder/"ar_JO-kareem-medium.onnx")
names=[x[0] for x in sqlite3.connect("build/library/deen.db").execute("select ar from names order by id")]
names[66]="الْأَحَد"
names[0]="الرَّحْمَان"
names[84]="ذُو الْجَلَالِ وَالْإِكْرَام"
names.extend(line.split("|")[0] for line in (assets/"prophet.tsv").read_text(encoding="utf8").splitlines())
assert len(names)==198
ffmpeg=shutil.which("ffmpeg") or "../.android-tooling/ffmpeg/ffmpeg.exe"
for n,name in enumerate(names):
    output=dest/f"{n}.ogg"
    if output.exists():continue
    with wave.open(str(folder/"name.wav"),"wb") as wav:
        voice.synthesize_wav(name,wav,syn_config=SynthesisConfig(length_scale=1.17))
    subprocess.run([ffmpeg,"-v","error","-y","-i",str(folder/"name.wav"),"-c:a","libopus","-b:a","24k","-ar","24000",str(output)],check=True)
    if n%20==0:print(n,flush=True)
