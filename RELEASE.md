# Building and checking RIVETWREN

Use a clean working copy on macOS with a local JDK 25, Python 3 and a disposable copy of Ghidra 12.2 PUBLIC. The runner looks for `ghidra_12.2_PUBLIC` beside the working directory. If it’s somewhere else, pass `--ghidra` followed by the path to that copy.

The fixture creates a small synthetic program and runs the Decompiler in a private profile. It also clones the Ghidra modules because the language tools can write lock files alongside their inputs. If the clone or profile checks fail, stop rather than pointing the tests at a regular installation or a personal project.

## Build from the source root

```sh
python3 -I -B build.py verify
python3 -I -B build.py unit
python3 -I -B build.py build
```

`verify` checks the host and public APIs. `unit` runs the matcher on synthetic strings. `build` repeats those checks, compiles the extension and writes its ZIP under `dist/`.

## Test the package

```sh
python3 -I -B build.py stock
python3 -I -B build.py test --component-keys
python3 -I -B src/test/check_archive.py
```

The stock run checks Ghidra’s own Find behavior. The component run exercises the bar’s Swing key bindings without relying on window focus. **Save `evidence/test.txt` and the renders before the next run.** Both modes use the same filenames.

```sh
python3 -I -B build.py test
python3 -I -B src/test/check_archive.py
```

The second run sends key events to focused controls inside the test window. Check that Esc returns focus to the Decompiler and that the shortcut reopens the bar with the query focused. Neither mode sends system keystrokes or installs the extension.

For a quick check of the search results, `beacon` in the fixture’s `BeaconValue` function should give four matches, three with Whole word, and one with both filters. Check that browsing the list preserves an existing selection and that switching functions drops the old rows.

Keep the two sets of logs separate. Look for fixture cleanup, unchanged distribution fingerprints and matching ZIP and JAR hashes. Record mouse gestures, More/Done, paging, theme changes and assistive technology separately if you test them. A focused keyboard run alone doesn’t cover those interactions.

The ZIP must contain exactly seven entries under `GhidraDecompilerFind/`: `extension.properties`, `Module.manifest`, `README.md`, `THIRD_PARTY.md`, `LICENSE`, `lib/GhidraDecompilerFind.jar` and `lib/GhidraDecompilerFind-src.zip`. The archive check rejects missing, extra or duplicate entries. It compares the packaged MIT `LICENSE` byte for byte with the source copy and rejects unresolved notice placeholders.

## Why the ZIP still says GhidraDecompilerFind

The module is `GhidraDecompilerFind`, the entry point is `decompilerfind.DecompilerFindPlugin`, and the action is **Window → Decompiler Find**. The packager and archive checker expect `ghidra_12.2_PUBLIC_20261226_GhidraDecompilerFind.zip`. The date in that filename is inherited, and `12.2` is the Ghidra version. Use the recorded hash to identify a particular build.

## Before sharing the source or ZIP

1. Confirm permission to publish. Keep the MIT copyright and permission notices in `LICENSE` and the dependency notices in `THIRD_PARTY.md` intact.
2. Build in a clean copy and run the checks above. Verify the notice in the ZIP and record fresh hashes for that build.
3. Review the files for credentials, private paths, unintended changes and third-party material.

The source set is listed below. The empty `Module.manifest` is intentional. Keep distributions, local projects, profiles, logs, renders and build outputs out of this set, even if they aren’t caught by `.gitignore`.

```text
.gitignore
LICENSE
README.md
FIRST-USE.md
THIRD_PARTY.md
RELEASE.md
Module.manifest
extension.properties
build.py
src/main/java/decompilerfind/DecompilerFindPlugin.java
src/main/java/decompilerfind/FindBar.java
src/main/java/decompilerfind/FindProvider.java
src/main/java/decompilerfind/MatchBrowser.java
src/main/java/decompilerfind/Matches.java
src/main/java/decompilerfind/SearchStrip.java
src/test/check_archive.py
src/test/java/decompilerfind/MatchesTest.java
src/test/java/fixture/ExtensionCheck.java
src/test/java/fixture/Render.java
src/test/java/fixture/StockCheck.java
```
