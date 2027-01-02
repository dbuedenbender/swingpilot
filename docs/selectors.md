# Selectors

| Selector | Finds |
|---|---|
| `saveButton` or `name=saveButton` | Component whose `getName()` is `saveButton` |
| `JButton`, `javax.swing.JButton` | Components of that class or a subclass |
| `text=Save`, `text*=Sav` | Buttons, menu items, labels and text fields by text (exact, blanks around the text ignored, or part) |
| `tooltip=Print`, `tooltip*=Prin` | Components by tooltip, often the only text of an icon button |
| `title=Recipe`, `title*=Rec` | Panels by the caption of their titled border, e.g. `within=title=Recipe` |
| `label=Name` | The component a `JLabel` "Name" or "Name:" points at (`setLabelFor`), otherwise the field it stands next to |
| `field=txtEmail`, `field=CustomerPanel.txtEmail` | The component held by a Java field of its parent container or window, optionally qualified with the declaring class |
| `accessible=Save`, `accessible=push button` | Accessible name, description or role |
| `ref=JFrame[0]/JRootPane[0]/...` | The path that `swing_find` and `swing_get_view` return |
| `uid=c12` | The stable id that `swing_get_node`, `swing_get_view` and `swing_find` return; survives popups and dialogs |

`within=<selector>` limits the search to the first match of another selector, and `nth=<index>` or `nth=last`
picks one of several matches. There are no CSS selectors.

Captions written as HTML match by the text the user sees: `text=Save all` finds a button with the text
`<html><b>Save</b> all</html>`. The raw text still matches. This applies to all the selectors above that compare
text, to menu paths, tab titles and deny patterns. Results show the raw text.

`label=` first looks for labels linked with `setLabelFor`. Only when none has the text does it use the position:
the label directly before the field on the same line, or else the one directly above it, in the same container.
Such a component carries `labelInferred: true` in the results. When two labels or two fields are possible there is
no match; use a name, `within=` or `uid=` then.

Many older Swing apps never call `setName()`. For those, `field=`, `label=`, `text=`, `tooltip=` and `ref=` are
the way in. `swing_get_node`, the view and the tree show the Java field and its declaring application class
(`field` and `fieldClass`) for a component that is stored in a field of its parent container, window or enclosing
application instance. `field=` searches those fields with reflection through the parent containers, windows and
enclosing instances; the result is cached weakly per component and each lookup has a short time limit. When the
Java module system blocks reflection into an application class, the node and view carry `fieldError` with the
`--add-opens` option that makes it readable. Recorded plans use `field=` when the target has no component name.
Paths break when the layout changes, so prefer field, labels, texts and tooltips. Panels with a titled border
report their caption as `title`, which tells the agent which group a field or button belongs to.

Tables, lists, combo boxes and trees report the text their cell renderers show, not the `toString()` of the
model values. Password fields show `***`, are marked `redacted` and cannot be found with `text=`.
