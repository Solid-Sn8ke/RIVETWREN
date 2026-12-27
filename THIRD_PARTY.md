# RIVETWREN: dependencies and notices

RIVETWREN continues the independent Decompiler Find project. It’s separate from Ghidra Guide and has no affiliation with or endorsement from the Ghidra project. Ghidra is named here to identify the host. Its name, marks, code, interface and assets belong to their respective owners.

## What the extension uses

**Ghidra 12.2 PUBLIC** supplies the Decompiler, Docking, program and plugin APIs. The controls use Ghidra’s widgets and the active look and feel. The extension does not bundle Ghidra, its libraries, the native decompiler, icons or fonts.

The Ghidra distribution’s `LICENSE` identifies the Apache License, Version 2.0. For additional terms, see the distribution’s `licenses/` directory and the notices in each module. For example, `Ghidra/Features/Decompiler/LICENSE.txt` covers zlib material in the native decompiler sources under the zlib license.

**Java 25** provides Swing, the standard library and the JVM. Building the extension requires a JDK, which is not included. **Python 3** runs the build and archive checks. The Java plugin itself doesn’t need Python.

## What stays in the source tree

The synthetic fixtures and test harness are for development. They aren’t part of the extension ZIP. Test renders can show Ghidra’s interface and graphics, so they stay with the local verification records.

## Project license

The [MIT License](LICENSE) covers RIVETWREN. Ghidra and the other dependencies retain their own terms. The extension ZIP includes `LICENSE` alongside this file.
