# A first search with RIVETWREN

Open a function in Ghidra’s primary Decompiler. With the plugin enabled, choose **Window → Decompiler Find** or press **⌥⇧⌘F**. If you pressed **⌘F** and got a separate dialog, that’s Ghidra’s built-in Find.

Try a short name you can see in the function. **Return** takes you to the first match. **Shift+Return** goes the other way, so you can start at the bottom of a long function just as easily. A blank search or a search with no matches leaves the cursor alone.

## Reading the list

Press **↓** in the search field to open **Results**. Two matches on the same line get separate rows. For example, the second `beacon` in `Beacon beacon` might look like this:

```text
L2:8  Beacon ‹beacon›
```

That’s line 2, column 8. The `‹ ›` marks show which occurrence you’re looking at. An ellipsis means the preview has been shortened, not that the match ends there.

| While the list has focus | What happens |
| --- | --- |
| ↑ / ↓ | Browse one match at a time, wrapping at either end. |
| Home / End | Select the first or last row. |
| Page Up / Page Down | Move through a longer list a page at a time. |
| Return, **Go** or double-click | Jump to the selected match and return to the field. |
| Esc or **Back** | Return to the field without jumping. |

**Esc** in the field closes the bar. If you had selected text in the Decompiler before searching, the selection stays yours. Look at the cursor or hover over the count to see where a jump landed.

## A few details that explain the results

**Whole word** treats letters, digits, underscores and combining marks as part of a word. So `foo` matches `foo(x)` but skips `foo_2`. Punctuation is literal: you can paste `[a+b]` straight into the field. Turn on **Match case** when capitalization matters.

A long line can wrap across the screen and still count as one line. A match can cross that wrap, but it can’t cross into a different logical line. Columns start at one and count UTF-16 units. Text beyond the last row the Decompiler can address is left out.

On a small dock, `Aa`, `↑` and `↓` on the bar stand for Match case, Previous and Next. **More (1)** means Whole word is on. Open **More** for the extra controls and use **Done** or **Esc** to get back. Tab and Shift+Tab move between controls. Space toggles a focused checkbox.

**Clear** is handy if you want to try another name with the same filters. **Reset** clears the field and turns both filters off. Switching to a different function in the same program keeps the query. If there’s no current function, display one in the primary Decompiler to resume searching.
