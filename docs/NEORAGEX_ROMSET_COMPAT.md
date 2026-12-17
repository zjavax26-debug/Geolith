# Legacy NeoRAGEx PC ROM-set compatibility

This work is isolated on the `neoragex-romset-compat` branch. It does not modify `main`.

## Test archive examined

The supplied `mslug.zip` contains nine top-level members, all using the legacy `.rom` extension:

| Member | Uncompressed size | CRC32 in supplied archive | Lithogen database CRC32 |
|---|---:|---:|---:|
| `201-p1.rom` | 2 MiB | `08d8daa5` | `08d8daa5` |
| `201-s1.rom` | 128 KiB | `2f55958d` | `2f55958d` |
| `201-m1.rom` | 128 KiB | `c28b3253` | `c28b3253` |
| `201-v1.rom` | 4 MiB | `23d22ed1` | `23d22ed1` |
| `201-v2.rom` | 4 MiB | `472cf9db` | `472cf9db` |
| `201-c1.rom` | 4 MiB | `d00bd152` | `72813676` |
| `201-c2.rom` | 4 MiB | `ddff1dea` | `96f62574` |
| `201-c3.rom` | 4 MiB | `d3d5f9e5` | `5121456a` |
| `201-c4.rom` | 4 MiB | `5ac1d497` | `f4ad59a3` |

The program, text, audio and voice members have CRCs matching the current Lithogen MAME-derived recipe. The four graphics members have the expected size but different CRCs. Historical MAME discussions report the same old Metal Slug graphics CRC differences, so the archive appears to be a legacy data variant rather than an arbitrary collection of renamed files.

The supplied game ZIP does not contain the Neo Geo BIOS. For an actual device test, the selected ROM folder must also contain a BIOS archive accepted by the existing Geolith configuration (normally `neogeo.zip` for MVS).

## Compatibility implementation

The Lithogen patch adds one narrowly scoped lookup rule:

- First, retain the normal complete filename match.
- Next, accept a member ending in `.rom` only when its basename before the extension exactly matches the basename expected by the MAME recipe, ignoring case. For example, `201-c1.rom` can satisfy a request for `201-c1.c1`.
- Do not match by prefix, file order, size alone, or approximate names.
- Continue to run the ordinary recipe CRC check after extracting the member.

Geolith retains its existing strict-CRC-first behavior. If all required members are found and the only failure is CRC mismatch, it retries in non-strict compatibility mode. Warnings from that retry are sent to Android Logcat with the `Geolith` tag and appear in NeoLith's EVENTS panel. This makes the four accepted graphics CRC differences visible rather than silently hiding them.

This does not certify that the converted graphics are correct. It only allows the converter to process this older member naming and CRC variant; the resulting `.NEO` image must be tested in the emulator.

## EXE inspection

The supplied NeoRAGEx executable was inspected as a PE file without running it. Its strings include PECRYPT 1.02 loader/protection diagnostics and anti-debug references; a clear plaintext ROM-member map or conversion table was not recovered in the initial static pass. The current compatibility work is therefore based on the actual ZIP members and Lithogen's MAME-derived recipe, not assumptions extracted from the EXE.

## Device verification checklist

1. Put `mslug.zip` and a valid `neogeo.zip` BIOS in the same selected folder.
2. Select Metal Slug in Geolith and start conversion.
3. Confirm the EVENTS panel reports the accepted CRC warnings for the four C-ROM members.
4. Confirm conversion creates `mslug.neo` and launches the game.
5. Check title screen, sprites, backgrounds, animation, audio and gameplay. If graphics are corrupt, preserve the EVENTS log and compare the old C-ROM contents before changing any decryption code.

The supplied ROM and EXE are test inputs only; neither is included in this repository.
