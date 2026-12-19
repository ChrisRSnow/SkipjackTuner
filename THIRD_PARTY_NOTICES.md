# Third-party notices

## SwiftF0 — the tuner's second opinion

The weights in `app/src/main/resources/swiftf0.bin` are converted from the
[swift-f0](https://github.com/lars76/swift-f0) package's published model
(Nieradzik, *SwiftF0*, arXiv 2508.18440), and `theory/SwiftF0.kt` follows its
network. MIT License, Copyright (c) 2025-2026 Lars Nieradzik; the full text is in
`app/src/main/resources/swiftf0-LICENSE.txt`, shipped with the weights.

## Libraries

Built with Jetpack Compose, Kotlin, kotlinx.coroutines and AndroidX (all Apache
License 2.0).

## Development tools

`tools/swiftf0_export.py` reads the swift-f0 package's ONNX model with numpy and
onnx (both under permissive licences), installed from PyPI; they're not bundled.
The tuner corpus (`tools/tuner_corpus.py`) uses public recordings that stay
outside the repo, each under its own licence: see the README.
