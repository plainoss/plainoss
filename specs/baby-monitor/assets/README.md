# YAMNet model

The nursery's cry detection and what it hears (`media/YamnetClassifier.kt`). The iOS app bundles this same file (see
`iosApp/project.yml`) and runs it with the TensorFlow Lite C API (`iosApp/BabyMonitor/Media/YamnetClassifier.swift`).

- `yamnet.tflite`: YAMNet, float32, as published for the MediaPipe Audio Classifier:
  https://storage.googleapis.com/mediapipe-models/audio_classifier/yamnet/float32/latest/yamnet.tflite
  (downloaded 2026-12-03, 4,126,810 bytes, SHA-256 `4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf`).
  Input: 15,600 float samples (0.975 s of 16 kHz mono, −1..1); output: 521 AudioSet class scores.
- The class names (`yamnet_label_list.txt` in the model's metadata: the `.tflite` carries them as an appended zip) are
  generated into shared code by `tools/gen-yamnet-labels.py` (`shared/.../noise/YamnetLabels.kt`; run it again after
  replacing the model). Shared code reads the scores by class index (`shared/.../noise/SoundCategories.kt`: index 19 is
  "Crying, sobbing", 20 "Baby cry, infant cry"; tests check those indices against the names), and the parent's
  "what the nursery hears" details show the names of the top classes.

Licence: Apache License 2.0. YAMNet is by Google (https://github.com/tensorflow/models/tree/master/research/audioset/yamnet,
model card https://www.kaggle.com/models/google/yamnet); trained on AudioSet. Runtime: LiteRT
(`com.google.ai.edge.litert:litert`), also Apache 2.0.
