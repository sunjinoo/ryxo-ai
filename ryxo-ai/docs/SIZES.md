# Install sizes, file by file

Generated from the model catalog, the runtime catalog and the speech manifest by
`com.ryxo.ai.install.SizeReport`, on the build machine, for `linux-x64`. Sizes are the
publisher's own byte counts; totals are decimal gigabytes, the way the product quotes them.

```
lite on linux-x64
  core  0.55 GB
    Qwen2.5-0.5B-Instruct                                 522 MB     
    llama-cpp-linux-x64 b13068                            23.8 MB    
  total 0.55 GB

max on linux-x64
  core  5.47 GB
    Qwen2.5-7B-Instruct                                   3.99 GB    
    Qwen2.5-7B-Instruct                                   1.45 GB    
    llama-cpp-linux-x64 b13068                            23.8 MB    
  image-generation  1.80 GB
    sd-cpp-linux-x64 master-682da3a                       37.7 MB    
    Image model (SD 1.5, Q8_0)                            1.76 GB    
  total 7.27 GB

infinity on linux-x64
  core  6.05 GB
    Qwen2.5-7B-Instruct                                   3.99 GB    
    Qwen2.5-7B-Instruct                                   1.45 GB    
    llama-cpp-linux-x64 b13068                            23.8 MB    
    whisper-cpp-linux-x64 b5907                           10.4 MB    
    Speech recognition model                              574 MB     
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
  total 11.24 GB plus 1.80 GB optional

```

Max does not carry the speech recognition files, because it has no voice at all: that is
why it is 7.27 GB and not the 7.85 GB quoted before the voice was removed from it.

The portable Python runtime for the Egyptian voice is listed and measured, but marked as
not downloadable yet: the tree exists and was measured at 1,977,803,746 bytes, the
distributable archive has not been produced.
