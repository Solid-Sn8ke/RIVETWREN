# RIVETWREN

RIVETWREN adds a dockable Find bar to Ghidra’s Decompiler. When the same name turns up in a comment, a declaration and half a dozen expressions, you can skim the matching lines without losing your place.

**Project credit:** SN8KE

## Finding a match

With the plugin enabled, open **Window → Decompiler Find** (⌥⇧⌘F on macOS). Type a name, a few words from a comment, or even a fragment like `return 7;`. The count updates as you type. The cursor stays put until you choose a match.

If you already know which way to go, press **Return** for the first match or **Shift+Return** for the last. Keep pressing to move through the results in either direction. Both wrap around.

If you’d rather see the lines first, press **↓** in the search field or choose **Results**. Use **↑** and **↓** to browse, then **Return** to jump. **Esc** brings you back to the field without moving the Decompiler cursor. Press it again to close the bar.

### When the count looks too high

Suppose the function contains `Beacon`, `beacon`, `BEACON` and `BeaconValue`. A search for `beacon` finds all four. **Whole word** drops `BeaconValue`. With **Match case** on as well, just the lowercase `beacon` remains.

**Clear** keeps your filters for the next search. **Reset** switches both off and empties the field. If the dock is too small to show them, look under **More**.

## What gets searched

The bar follows the function displayed in the primary Decompiler, including its signature and comments. It doesn’t search the Listing, other functions or disconnected Decompiler windows. Switching functions keeps your query. Deactivating the program clears it.

If you’ve already selected some code, a jump leaves that selection alone. The cursor and the count in the bar tell you where you landed.

Ghidra’s own **⌘F** still opens its modeless Find dialog. That’s the one to use for regular expressions, **Find All**, or a search that starts at the cursor. RIVETWREN treats what you type as literal text.

## Compatibility

The tests use synthetic functions in Ghidra 12.2 PUBLIC on Apple silicon, with macOS and Java 25. They load the plugin in an isolated tool without installing it.

The name in the Window menu is still **Decompiler Find**. Ghidra knows the module as `GhidraDecompilerFind`, so you’ll also see that name on the ZIP. It shares an identity with earlier builds and isn’t meant to be installed alongside them.

In the source tree, `FIRST-USE.md` covers the finer points of navigation and `RELEASE.md` explains how to build and check the package.

## License

RIVETWREN uses the [MIT License](LICENSE). It’s an independent project, unaffiliated with Ghidra. See [THIRD_PARTY.md](THIRD_PARTY.md) for the dependencies and their terms.
