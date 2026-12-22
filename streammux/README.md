# StreamMux on Nuvio Mobile

A fork of [NuvioMobile](https://github.com/NuvioMedia/NuvioMobile) (GPL-3.0) that opens, signs in to a
StreamMux account and plays. Sources, languages and catalogs are set up in the account.

- **Build (Android):** `./gradlew :androidApp:assembleStreammuxDebug`. For iOS build the App Store edition
  with `-Pstreammux=true`. `-PstreammuxApiUrl=…` and `-PstreammuxLinkUrl=…` point it at a test server.
- **Our code:** `composeApp/src/*/kotlin/stream/streammux/app`. Upstream files only call into it, one line
  each, behind `StreamMuxConfig.ENABLED`; `git grep -n -i streammux -- '*/com/nuvio/*'` lists every hook.
- **Texts and pictures:** `streammux.gradle` renames Nuvio on each build, then lays `composeResources/`
  on top. `brand.py` draws the pictures.
- **Version:** `version.txt`, raised on every release. The updater asks streammux.stream for a newer one.
- **Follow upstream:** `git fetch upstream && git merge upstream/<branch>`, then build and run the tests.
