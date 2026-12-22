# Third-party notices

## Winlator X server

Merlot bundles an in-app X11 server derived from Winlator:

- Source: https://github.com/brunodev85/winlator-app
- Files: `app/src/main/java/com/winlator/**` and `app/src/main/cpp/winlator/**`
- License: GNU Lesser General Public License, version 2.1 (see the upstream `LICENSE` file)

Changes made for Merlot:
- The server runs inside the Merlot app without Winlator's activity, debug dialog, cursor
  locker, or Windows helper service.
- DRI3, Present and MIT-SHM extensions are disabled in `XServer.java`.
- The bundled native library is built from the upstream `app/src/main/cpp/winlator` sources by
  `app/src/main/CMakeLists.txt` (Gradle `externalNativeBuild`).

## PRoot

Merlot bundles PRoot and its loader to run the Wine root filesystem:

- Source: https://github.com/termux/proot/tree/v5.1.107.102 (version 5.1.107.102)
- Files: `app/src/main/jniLibs/arm64-v8a/libmw_proot.so` (PRoot executable) and
  `app/src/main/jniLibs/arm64-v8a/libmw_proot_loader.so` (guest ELF loader)
- License: GNU General Public License, version 2 or later (see the upstream `COPYING` file)
- Changes made for Merlot: the binaries are cross-compiled with Android NDK r27 for Android API 24
  and arm64-v8a, with 16 KB page alignment. `PROOT_UNBUNDLE_LOADER` is set to `/unused`; the app
  passes the loader path at run time through `PROOT_LOADER`. The `PT_TLS` program header alignment
  of `libmw_proot.so` is patched from 8 to 64 bytes after linking (same change as
  `termux-elf-cleaner`), because Android Bionic requires at least 64-byte TLS alignment on ARM64.

PRoot is statically linked with talloc 2.5.0:

- Source: https://www.samba.org/ftp/talloc/talloc-2.5.0.tar.gz
- License: GNU Lesser General Public License, version 3 or later (see the upstream `LICENSE` file)
