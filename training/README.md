# Training the tip network

`tip.onnx` compares the picture before and after a throw and marks the tip of the new dart.

1. Put the `throws/` folder of the [dartscribe data set](https://huggingface.co/datasets/geforcefan/dartscribe) into `full/throws`.
2. `pip install torch torchvision onnx onnxruntime opencv-python-headless pyyaml`
3. `python prep.py` crops the photos to the board and writes `index.json`.
4. `python train.py 18 tipA`, then `python train.py 24 tipB tipA.pt` (Apple GPU, about one hour in total).
5. `python export.py tipB.pt tip.onnx`

Six recording sessions are never used for training, only for checking. The percentages printed during training are too low: misses are counted as errors because the labels write them differently. Use `./gradlew :core:compare` for real numbers.
