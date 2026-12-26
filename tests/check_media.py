"""Inspect exported files locally. Requires Pillow for photos and ffprobe for video."""
import argparse
import json
import subprocess
import xml.etree.ElementTree as ET
from fractions import Fraction
from pathlib import Path


def inspect(path, fps):
    if path.suffix.lower() in (".jpg", ".jpeg"):
        from PIL import Image
        with Image.open(path) as image:
            image.load()
            exif = image.getexif()
            gps = exif.get_ifd(34853)
            print(f"JPEG {image.width} × {image.height} · orientation {exif.get(274)}")
            print("Location in EXIF", {1, 2, 3, 4}.issubset(gps))
    elif path.suffix.lower() == ".gpx":
        root = ET.parse(path).getroot()
        track = root.findall(".//{*}trkpt")
        assert track and all(-90 <= float(t.get("lat")) <= 90 and
                             -180 <= float(t.get("lon")) <= 180 for t in track)
        print(f"GPX · {len(track)} valid track points")
    elif path.suffix.lower() == ".mp4":
        info = json.loads(subprocess.check_output([
            "ffprobe", "-v", "error", "-print_format", "json",
            "-show_streams", "-show_format", str(path)
        ]))
        streams = info["streams"]
        video = next(s for s in streams if s.get("codec_type") == "video")
        audio = next((s for s in streams if s.get("codec_type") == "audio"), None)
        rate = float(Fraction(video["avg_frame_rate"]))
        duration = float(video["duration"])
        print(video["codec_name"], video["width"], "×", video["height"],
              f"· {rate:.2f} average fps · {duration:.2f} s")
        if fps and rate < fps * .95:
            print("Below target frame rate. Try Direct video or a lower resolution.")
        tags = info["format"].get("tags", {})
        print("Location in container", any(k.startswith("location") for k in tags))
        if audio:
            delta = abs(float(audio["duration"]) - duration)
            print(audio["codec_name"], f"· track duration difference {delta:.2f} s")
            if delta > .5:
                print("Check audio continuity during playback.")
        else:
            print("No audio track")
    else:
        raise ValueError("Expected JPEG, MP4 or GPX")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("files", nargs="+", type=Path)
    parser.add_argument("--fps", type=float, default=None)
    args = parser.parse_args()
    for file in args.files:
        print(file.name)
        inspect(file, args.fps)
