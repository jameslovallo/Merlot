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
