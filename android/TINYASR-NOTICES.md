# TinyASR third-party notices

CastDoo integrates TinyASR from https://github.com/dkaraush/tinyasr.

TinyASR code and model files: Copyright their respective contributors; licensed under the Apache License, Version 2.0. The license is available at https://www.apache.org/licenses/LICENSE-2.0.

Silero VAD: licensed under the MIT License; see https://github.com/snakers4/silero-vad.

TinyASR engine is compiled from the upstream GitHub repository during Android CI. User-selected language models and the VAD asset are downloaded separately on device and are not embedded in the APK.

Changes made by CastDoo: Android JNI bindings, Android RecognitionService adapter, model download manager and AI chat integration.
