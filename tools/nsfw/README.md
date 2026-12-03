# NSFW model tooling

Produces `app/src/main/assets/nsfw.tflite`, the on-device adult-image classifier.

## Source model

- GantMan/nsfw_model, MobileNetV2 140 224, Keras `.h5` inside the release zip
- Tag: `1.2.0`
- URL: https://github.com/GantMan/nsfw_model/releases/download/1.2.0/mobilenet_v2_140_224.1.zip
- Zip SHA-256: `22c0892695929639c16ea302996b8f64df9c52e7a6c1d874c1de1047bfe109f7`
- License: MIT (https://github.com/GantMan/nsfw_model/blob/master/LICENSE.md)
- Input: `[1,224,224,3]` float32, RGB, pixel/255 (0..1). Output `[1,5]` in order
  `drawings, hentai, neutral, porn, sexy` (from the model's `class_labels.txt` and `predict.py`).

## Output model

- float16 TFLite, 8685760 bytes
- SHA-256: `9e8af7b8523eeb6b2ff7ada59d5be0b497b0ec7b402af0ec296ef8f9268baad9`

## Regenerate

System Python has no TensorFlow wheels, so use uv with Python 3.11:

```
cd tools/nsfw
uv venv --python 3.11 .venv
uv pip install --python .venv/bin/python -r requirements.txt
.venv/bin/python -I convert.py [--images DIR]
```

`--images` takes a folder of normal `.jpg`/`.png` photos to add to the 20 random-noise
validation inputs. Use ordinary photos only. The script checks the zip hash, converts,
compares Keras vs TFLite outputs (fails if any class differs by more than 0.05),
and writes the asset. Downloads go in `work/` (git-ignored).
