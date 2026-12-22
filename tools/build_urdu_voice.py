"""Verify the optional download and prepare bundled tokens and attribution.

This is the non-commercial Urdu MMS voice. See assets/licenses/urdu-voice.txt.
The model itself must stay outside the APK.
"""
import hashlib
from pathlib import Path
import requests

src = Path("build/urdu")
src.mkdir(parents=True, exist_ok=True)
assets = Path("app/src/main/assets")
revision = "713eced25f3a006cc8a74f9260ce3a771f998fce"
base = f"https://huggingface.co/codebucketsolutions/bolo-mms-tts-urdu/resolve/{revision}"


def fetch(name, digest):
    path = src / name
    if not path.exists():
        r = requests.get(f"{base}/{name}", timeout=180)
        r.raise_for_status()
        path.write_bytes(r.content)
    if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
        raise ValueError(f"Unexpected source file {name}")
    return path


def build():
    path = fetch("model.onnx", "a6c07f2bdcc77489d65e727c9fd0c2057384965347845df814997b6f54f147f4")
    tokens = fetch("tokens.txt", "d977e808bc3a4ba4ee4e899e6df424a98d6f6c1bd90c56cd27f7b17638ade2d0")
    (assets / "urdu-tokens.txt").write_bytes(tokens.read_bytes())
    credit = fetch("ATTRIBUTION", "e0406949a1a96aa116dd50504808244af179a3d14372e2d8f03fc6248162d96d")
    license_file = fetch("LICENSE", "41003d4a74749c0220e33dd415042164b5a1093ed401f36277234f772d22d3d0")
    (assets / "licenses/urdu-voice.txt").write_bytes(
        credit.read_bytes() + f"\nAdapted from {base}/model.onnx\n"
        "Namaz Timings downloads the original voice only on request.\n\n".encode()
        + license_file.read_bytes()
    )


if __name__ == "__main__":
    build()
