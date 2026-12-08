# Encryption at rest for installed components

## What is encrypted

Every installed component file (engine weights, speech model, image model, recognition model, bundled runtime) is
meant to be stored as an encrypted file, so that nothing sits in plain text in the install directory.

The cipher and the vault that serves decrypted files to the engines are implemented and covered by the self-test.
The installer wiring that encrypts each component as it lands is the remaining step, listed under "Not yet done"
below: until it is in, a component installed by the current build is still plain on disk.

## How

- AES-256-GCM, in 64 KiB records, so a 5 GB model streams through without being held in memory.
- Each record has its own nonce and its own authentication tag, and the record index is authenticated as additional
  data, so records cannot be reordered or swapped between files.
- The header records the component id, the plaintext size, the plaintext SHA-256 and the key id. The key id makes a
  file from another installation fail immediately instead of producing garbage.
- After decryption the whole plaintext is checked against the recorded SHA-256, so a truncated or altered file fails
  loudly rather than producing a model that quietly misbehaves.
- On first use a component is decrypted into the cache directory, because the inference engines need a real file to
  map. That copy is deleted when the application exits and can be deleted from settings at any time.

## The key

- One key per installation, created on first run and stored in `keystore.json` in the application data directory.
- It is derived with PBKDF2-HMAC-SHA256 (210,000 iterations, 256-bit) from a random 32-byte secret created on this
  machine, mixed with the machine identifier (`/etc/machine-id` on Linux, `MachineGuid` on Windows,
  `IOPlatformUUID` on macOS), with a random 16-byte salt.
- On Linux the keystore file is created owner-read/write only.

## What this protects, honestly

It protects against:

- copying an installed component to another machine and using it there;
- dropping a component into another program, or into a repackaged build, and having it load;
- casual sharing of the installed files;
- silent corruption: any changed byte is detected.

It does **not** protect against:

- the person who owns the machine and runs the application on it. The application must decrypt locally, with no
  server involved, so the key must be obtainable locally. Anyone who reverse-engineers the application on their own
  machine can recover the key and decrypt their own copy.
- a machine identifier that the operating system will not provide, in which case the key is bound to the install
  directory only, which is weaker.

Making it stronger than that requires a server (key never reaches the client) or dedicated hardware. Both contradict
an offline-first desktop application, so this is the honest ceiling, and the product says so rather than implying
more.

## Not yet done

- Windows DPAPI wrapping of the keystore secret (written, unverified on real hardware).
- Encrypting the components during the installer run itself; today the installer stages plaintext and encrypts as the
  last step of each component, which leaves a plaintext file on disk for the duration of that step.
