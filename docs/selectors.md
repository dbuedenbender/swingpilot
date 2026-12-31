# Selectors

| Selector | Finds |
|---|---|
| `saveButton` or `name=saveButton` | Component whose `getName()` is `saveButton` |
| `JButton`, `javax.swing.JButton` | Components of that class or a subclass |
| `text=Save`, `text*=Sav` | Buttons, menu items, labels and text fields by text (exact, blanks around the text ignored, or part) |
| `tooltip=Print`, `tooltip*=Prin` | Components by tooltip, often the only text of an icon button |
| `title=Recipe`, `title*=Rec` | Panels by the caption of their titled border, e.g. `within=title=Recipe` |
| `label=Name` | The component a `JLabel` "Name" or "Name:" points at (`setLabelFor`) |
| `accessible=Save`, `accessible=push button` | Accessible name, description or role |
| `ref=JFrame[0]/JRootPane[0]/...` | The path that `swing_find` and `swing_get_view` return |
| `uid=c12` | The stable id that `swing_get_node`, `swing_get_view` and `swing_find` return; survives popups and dialogs |

`within=<selector>` limits the search to the first match of another selector, and `nth=<index>` or `nth=last`
picks one of several matches. There are no CSS selectors.

Many older Swing apps never call `setName()`. For those, `label=`, `text=`, `tooltip=` and `ref=` are the way
in. Paths break when the layout changes, so prefer labels, texts and tooltips. Panels with a titled border report
their caption as `title`, which tells the agent which group a field or button belongs to.

Tables, lists, combo boxes and trees report the text their cell renderers show, not the `toString()` of the
model values. Password fields show `***`, are marked `redacted` and cannot be found with `text=`.
