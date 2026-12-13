# Release signing keys

Every RYXO AI archive is published with a detached OpenSSL signature, `<archive>.sig`, made with a
self-signed key. A signature proves the archive is the one this key signed and that nothing inside it
changed. It does not make the publisher publicly trusted.

Check one:

    openssl dgst -sha256 -verify release-keys/<key>.pub.pem -signature <archive>.sig <archive>

## Keys

| key | fingerprint (SHA-256) | signs |
| --- | --- | --- |
| ryxo-release-2026-12-13 | `DD:E9:A2:E5:39:D2:71:9C:58:A3:6D:AE:D6:DD:F9:5B:6E:1C:BA:80:BF:AE:39:13:11:6B:1D:63:BD:E2:33:71` | the ai-2026-12-12.12 archives published on 2026-12-13 |
| ryxo-release-2026-12-12 | `05:25:18:06:4D:4D:72:94:5B:9D:20:2C:72:15:DC:D3:A7:22:B4:9B:7A:54:46:C3:1B:EF:6D:16:9E:95:32:BF` | the first cut of ai-2026-12-12.12 |

The key that signed ai-2026-12-11.11 and earlier had the fingerprint
`7C:58:29:8B:0E:ED:84:3B:99:E0:95:B9:97:26:71:0B:4C:85:38:B4:BD:E0:3A:9D:19:37:D8:2E:90:41:58:14`
and its private half was lost when the build machine was wiped, so it cannot sign anything else.
Archives published before this key still verify against that older fingerprint.

The 2026-12-13 key was cut because the private half of the 2026-12-12 key could not be taken out of
the password manager it was stored in on the machine that signs releases, so the release could not be
signed with it a second time. The 2026-12-12 public half stays here because archives signed by it in
the first cut of the release still verify against it.

The private halves are never kept in this repository. The current one is held in the owner's password
manager and is used only on the build machine while a release is being signed.
