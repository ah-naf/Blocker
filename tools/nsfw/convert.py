"""Download the GantMan nsfw_model MobileNetV2 (Keras .h5), convert to float16
TFLite, validate against Keras, and write app/src/main/assets/nsfw.tflite.

Run with: .venv/bin/python -I convert.py [--images DIR]   (DIR: normal photos only)
"""
import argparse
import hashlib
import sys
import urllib.request
import zipfile
from pathlib import Path

import numpy as np
import tensorflow as tf
import tensorflow_hub as hub
from PIL import Image

URL = "https://github.com/GantMan/nsfw_model/releases/download/1.2.0/mobilenet_v2_140_224.1.zip"
ZIP_SHA256 = "22c0892695929639c16ea302996b8f64df9c52e7a6c1d874c1de1047bfe109f7"
H5_IN_ZIP = "mobilenet_v2_140_224/saved_model.h5"
LABELS = ["drawings", "hentai", "neutral", "porn", "sexy"]
TOLERANCE = 0.05

HERE = Path(__file__).resolve().parent
WORK = HERE / "work"
OUT = HERE.parent.parent / "app/src/main/assets/nsfw.tflite"


def sha256(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def fetch():
    WORK.mkdir(exist_ok=True)
    z = WORK / "mobilenet_v2_140_224.1.zip"
    if not z.exists():
        print("downloading", URL)
        urllib.request.urlretrieve(URL, z)
    got = sha256(z)
    if got != ZIP_SHA256:
        sys.exit(f"SHA-256 mismatch: expected {ZIP_SHA256}, got {got}")
    h5 = WORK / "saved_model.h5"
    if not h5.exists():
        with zipfile.ZipFile(z) as zf:
            h5.write_bytes(zf.read(H5_IN_ZIP))
    return h5


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--images", type=Path, help="folder of normal .jpg/.png photos")
    args = ap.parse_args()

    model = tf.keras.models.load_model(
        fetch(), custom_objects={"KerasLayer": hub.KerasLayer}, compile=False)
    assert model.input_shape == (None, 224, 224, 3), model.input_shape
    assert model.output_shape == (None, len(LABELS)), model.output_shape

    conv = tf.lite.TFLiteConverter.from_keras_model(model)
    conv.optimizations = [tf.lite.Optimize.DEFAULT]
    conv.target_spec.supported_types = [tf.float16]
    tflite = conv.convert()

    interp = tf.lite.Interpreter(model_content=tflite)
    interp.allocate_tensors()
    inp, out = interp.get_input_details()[0], interp.get_output_details()[0]
    print("tflite input", inp["shape"], inp["dtype"].__name__,
          "output", out["shape"], out["dtype"].__name__)
    assert list(inp["shape"]) == [1, 224, 224, 3] and list(out["shape"]) == [1, 5]

    rng = np.random.default_rng(0)
    samples = [rng.random((224, 224, 3), dtype=np.float32) for _ in range(20)]
    if args.images:
        for p in sorted(args.images.iterdir()):
            if p.suffix.lower() in (".jpg", ".png"):
                img = Image.open(p).convert("RGB").resize((224, 224))
                samples.append(np.asarray(img, dtype=np.float32) / 255.0)

    worst = 0.0
    for x in samples:
        x = x[None]
        ref = model.predict(x, verbose=0)[0]
        interp.set_tensor(inp["index"], x)
        interp.invoke()
        got = interp.get_tensor(out["index"])[0]
        worst = max(worst, float(np.abs(ref - got).max()))
    print(f"{len(samples)} inputs, max diff {worst:.6f}")
    if worst > TOLERANCE:
        sys.exit(f"validation FAILED (max diff {worst} > {TOLERANCE})")
    print(f"validation OK (max diff < {TOLERANCE})")

    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_bytes(tflite)
    print(f"wrote {OUT}: {len(tflite)} bytes, sha256 {sha256(OUT)}")


if __name__ == "__main__":
    main()
