"""Classify photos with MobileNetV2 and map supported ImageNet labels to Nutric."""

from io import BytesIO

import numpy as np
import onnxruntime as ort
from PIL import Image, ImageOps, UnidentifiedImageError


# ImageNet class indices from the MobileNetV2 model's synset list.
CATALOG = {937: "Брокколи", 943: "Огурцы", 948: "Яблоко", 954: "Банан"}
MEAN = np.array([0.485, 0.456, 0.406], dtype=np.float32)
STD = np.array([0.229, 0.224, 0.225], dtype=np.float32)


class LocalVision:
    def __init__(self, path):
        options = ort.SessionOptions()
        options.intra_op_num_threads = 2
        self.model = ort.InferenceSession(path, sess_options=options, providers=["CPUExecutionProvider"])
        self.input = self.model.get_inputs()[0].name

    def __call__(self, jpeg):
        try:
            with Image.open(BytesIO(jpeg)) as image:
                if image.width * image.height > 4_000_000:
                    return []
                crop = ImageOps.fit(ImageOps.exif_transpose(image).convert("RGB"), (224, 224))
                pixels = np.asarray(crop, dtype=np.float32) / 255.0
        except (UnidentifiedImageError, OSError, Image.DecompressionBombError):
            return []

        tensor = ((pixels - MEAN) / STD).transpose(2, 0, 1)[None]
        scores = self.model.run(None, {self.input: tensor})[0][0]
        probabilities = np.exp(scores - scores.max())
        probabilities /= probabilities.sum()
        top_indices = np.argsort(probabilities)[-3:][::-1]
        return [CATALOG[index] for index in top_indices if index in CATALOG and probabilities[index] >= 0.12]
