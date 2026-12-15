# Install sizes, file by file

Generated from the model catalog, the runtime catalog and the speech manifest by
`com.ryxo.ai.install.SizeReport`, on the build machine, for `linux-x64`. Sizes are the
publisher's own byte counts; totals are decimal gigabytes, the way the product quotes them.

Every number in the table below is a **download** size: the bytes fetched from the publisher. What
those same files occupy once they are installed is different, and the measured figures are in
"Download and disk" at the end of this file. The application says "to download" wherever it shows
one of these numbers for that reason.

```
lite on linux-x64
  core  0.55 GB
    Qwen2.5-0.5B-Instruct                                 522 MB     
    llama-cpp-linux-x64 b13068                            23.8 MB    
  total 0.55 GB

max on linux-x64
  core  2.42 GB
    Phi-3.5-mini-instruct                                 2.39 GB    
    llama-cpp-linux-x64 b13068                            23.8 MB    
  image-generation  1.80 GB
    sd-cpp-linux-x64 master-682da3a                       37.7 MB    
    Image model (SD 1.5, Q8_0)                            1.76 GB    
  total 4.22 GB

infinity on linux-x64
  core  6.05 GB
    Qwen2.5-7B-Instruct                                   3.99 GB    
    Qwen2.5-7B-Instruct                                   1.45 GB    
    llama-cpp-linux-x64 b13068                            23.8 MB    
    whisper-cpp-linux-x64 b5907                           10.4 MB    
    Speech recognition model                              574 MB     
  vision  5.54 GB
    Qwen2.5-VL-7B-Instruct vision model (Q4_K_M)          4.68 GB    optional  
    Qwen2.5-VL-7B-Instruct vision projector (mmproj)      853 MB     optional  
  image-generation  1.80 GB
    sd-cpp-linux-x64 master-682da3a                       37.7 MB    optional  
    Image model (SD 1.5, Q8_0)                            1.76 GB    optional  
  voice-output  5.18 GB
    Portable Python runtime for the voice                 1.98 GB    (not downloadable yet)
    Egyptian voice: t3_mtl23ls_v2.safetensors             2.14 GB    
    Egyptian voice: s3gen.pt                              1.06 GB    
    Egyptian voice: ve.pt                                 5.70 MB    
    Egyptian voice: conds.pt                              107 KB     
    Egyptian voice: grapheme_mtl_merged_expanded_v1.json  70.0 KB    
  total 11.24 GB plus 7.34 GB optional

```

Max does not carry the speech recognition files, because it has no voice at all: that is
why it is 7.27 GB and not the 7.85 GB quoted before the voice was removed from it.

Image understanding is the 5.54 GB `vision` block, and it is optional on Infinity: two files,
the Qwen2.5-VL-7B-Instruct Q4_K_M weights (4,683,072,032 bytes) and its Q8_0 multimodal projector
(853,119,712 bytes), Apache-2.0, downloaded from the ggml-org Hugging Face repository at a pinned
revision. Neither file is in any edition's bundled total, so Infinity is still 11.24 GB to download
without it. Max and Lite are never offered it, because they do not carry the capability.

A second vision engine is catalogued as an optional alternate and is never installed by the
plan: Qwen2.5-VL-7B-Instruct abliterated, Q4_K_M weights (4,683,073,952 bytes) plus its Q8_0
projector (853,119,712 bytes), 5,536,193,664 bytes together, Apache-2.0 inherited from its base
model huihui-ai/Qwen2.5-VL-7B-Instruct-abliterated, from mradermacher's repository at a pinned
revision. The standard Qwen2.5-VL engine stays the default; this one is only downloaded if the
owner chooses it in the model library. Infinity only, for the same reason as the standard engine.

The portable Python runtime for the Egyptian voice is listed and measured, but marked as
not downloadable yet: the tree exists and was measured at 1,977,803,746 bytes, the
distributable archive has not been produced.

## Download and disk

Measured on the build machine with a complete Lite install (`linux-x64`, Qwen2.5-0.5B-Instruct
Q5_K_M), by taking `du -sb` of the package, the application folder and the data folder.

| What | Bytes | What it measures |
| --- | --- | --- |
| `ryxo-ai-lite-linux-x64.tar.gz` | 41,519,627 | the package as it is downloaded: application, its jars and its own Java runtime, compressed |
| the same package unpacked | 105,130,769 | the application's own footprint on disk |
| components the installer downloads | 546,017,336 | engine model and llama.cpp runtime, stored encrypted |
| data folder after a complete install | 546,273,807 | models, runtimes, profile, logs |
| application plus data folder | 651,404,576 | about 0.65 GB: the real on-disk figure for Lite |
| cache while the engine runs | 607,126,022 | decrypted model (522,186,592) plus the unpacked runtime (~61 MB) |
| peak while the engine runs | about 1.2 GB | the two rows above together |
| cache after a clean exit | 8,192 | the decrypted copies are deleted at exit; only empty folders remain |

The 0.55 GB on the Lite card is the download figure: 546,017,336 bytes of components, in decimal
gigabytes the way the product quotes them. It does not include the application, and the two figures for
the application are the same package measured twice: 41.5 MB compressed as it is downloaded, 105.1 MB
once unpacked on disk. The cards quote the unpacked one because that is the space it takes. Closing the window removes the decrypted copies; a run that was
killed instead of closed leaves them, and the next clean exit removes them.

## Module trimming: the resolved list against the shipped list

jdeps over the product jar and every jar in lib resolves to java.base, java.desktop and
jdk.unsupported, plus jdk.jfr, which a library references and our own code does not. jlink adds
java.datatransfer, java.prefs and java.xml on its own, so the resolved image is 7 modules against
the 8 that packaging/build-lite.sh names (11 in the image, counting those dependencies).

| image | modules | --compress=zip-6 |
| --- | --- | --- |
| shipped list | 11 | 61,252,779 |
| resolved list | 7 | 61,126,840 |
| difference | 4 fewer | 125,939 bytes |

The 7-module image starts and renders: verified on 2026-12-08 with the real Arabic install
directory, no exception in the log. Not exercised on it: model download, PDF export, image
generation, voice synthesis, notifications. Trimming buys 0.13 MB and the compression already
bought 31 MB, so the shipped build keeps the current list. Do not re-open this for less than a
reason that is bigger than 0.13 MB.
