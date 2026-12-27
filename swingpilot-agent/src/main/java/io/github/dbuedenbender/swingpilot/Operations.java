/*
 * Copyright 2026 SwingPilot contributors
 * Derived from FxPilot 1.1.1 (https://github.com/dbuedenbender/fxpilot), Copyright 2026 FxPilot contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.dbuedenbender.swingpilot;

import java.awt.Component;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Registry of the operations behind {@code /exec} and the direct action endpoints. Each entry says whether it
 * only reads (allowed with GET and in read-only mode) or writes; dangerous sub-actions (closing windows) check
 * {@link Policy} inside the operation.
 */
final class Operations {

    enum Kind { READ, WRITE }

    interface Handler {
        Map<String, Object> apply(Map<String, String> p);
    }

    static final class Operation {
        final String name;
        final Kind kind;
        final Handler handler;

        Operation(String name, Kind kind, Handler handler) {
            this.name = name;
            this.kind = kind;
            this.handler = handler;
        }
    }

    private static final Map<String, Operation> OPS = new LinkedHashMap<>();

    static {
        write("click", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return InputOps.click(p);
            }
        });
        write("hover", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                InputOps.hover(c);
            }
        }));
        write("setText", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                Actions.setText(c, Params.req(p, "text"), Actions.Commit.parse(p.get("commit")),
                        Params.bool(p, "typed", false));
            }
        }));
        write("type", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                Actions.type(c, Params.req(p, "text"), Actions.Commit.parse(p.get("commit")));
            }
        }));
        write("pressKey", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return InputOps.pressKey(p);
            }
        });
        write("hotkey", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return InputOps.hotkey(p);
            }
        });
        write("select", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                Actions.select(c, p.get("value"), p.get("index"));
            }
        }));
        write("value", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                Actions.setValue(c, Params.req(p, "value"));
            }
        }));
        write("check", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                Actions.setChecked(c, Params.reqBool(p, "checked"));
            }
        }));
        write("expand", answering(new AnsweringAction() {
            @Override
            public Map<String, Object> run(Component c, Map<String, String> p) {
                boolean expanded = Params.bool(p, "expanded", true);
                return Actions.setExpanded(c, p.get("value"), p.get("index"), expanded);
            }
        }));
        write("focus", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                c.requestFocusInWindow();
            }
        }));
        write("selectRows", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                Actions.selectRows(c, p.get("indices"));
            }
        }));
        write("selectAll", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                Actions.selectAll(c);
            }
        }));
        write("clearSelection", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                Actions.clearSelection(c);
            }
        }));
        write("robotClick", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return InputOps.robotClick(p);
            }
        });
        write("robotDrag", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return InputOps.robotDrag(p);
            }
        });
        read("tableCell", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return TableOps.tableCell(p);
            }
        });
        /** Reads all rows by scrolling; lazy/database models may load data, so read-only allows it but it is not side-effect free. */
        read("tableRows", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                try {
                    return TableOps.tableRows(p);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new SwingPilotException(500, Codes.INTERRUPTED, "interrupted");
                }
            }
        });
        write("tableClick", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return TableOps.click(p);
            }
        });
        write("tableLookup", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                TableOps.lookup(c, p);
            }
        }));
        write("tableSelect", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                TableOps.select(c, p);
            }
        }));
        write("tableEdit", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return TableOps.edit(p);
            }
        });
        write("tableSort", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                TableOps.sort(c, p);
            }
        }));
        write("tableScroll", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                TableOps.scroll(c, p);
            }
        }));
        write("tree", answering(new AnsweringAction() {
            @Override
            public Map<String, Object> run(Component c, Map<String, String> p) {
                return Actions.treeAction(c, p);
            }
        }));
        write("tab", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                String action = p.get("action") == null ? "select" : p.get("action");
                if (!"select".equals(action)) {
                    throw new SwingPilotException(400, Codes.UNSUPPORTED_ACTION, "tab action must be select");
                }
                if (!(c instanceof javax.swing.JTabbedPane)) {
                    throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, Selectors.typeName(c) + " is no JTabbedPane");
                }
                Actions.select(c, p.get("tab"), p.get("index"));
            }
        }));
        write("menu", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return MenuOps.menu(p);
            }
        });
        write("contextMenu", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return MenuOps.contextMenu(p);
            }
        });
        write("contextMenuItem", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return MenuOps.contextMenuItem(p);
            }
        });
        write("scroll", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return ScrollOps.scroll(p);
            }
        });
        write("scrollTo", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                ScrollOps.scrollTo(c, p);
            }
        }));
        write("wheel", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return ScrollOps.wheel(p);
            }
        });
        write("drag", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return DragOps.drag(p);
            }
        });
        write("popup", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                WidgetOps.popup(c, p);
            }
        }));
        write("step", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                WidgetOps.step(c, p);
            }
        }));
        write("textAction", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) throws Exception {
                TextOps.textAction(c, p);
            }
        }));
        write("window", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return WindowOps.windowAction(p);
            }
        });
        read("idle", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return Edt.idle();
            }
        });
    }

    private interface ComponentAction {
        void run(Component c, Map<String, String> p) throws Exception;
    }

    /** An action on the component of selector/within/nth that also needs the request parameters. */
    private static Handler component(final ComponentAction action) {
        return new Handler() {
            @Override
            public Map<String, Object> apply(final Map<String, String> p) {
                return Params.action(p, new Edt.Action() {
                    @Override
                    public void run(Component c) throws Exception {
                        action.run(c, p);
                    }
                });
            }
        };
    }

    private interface AnsweringAction {
        Map<String, Object> run(Component c, Map<String, String> p) throws Exception;
    }

    /** Like {@link #component}, for an action whose result goes into the answer once it is done. */
    private static Handler answering(final AnsweringAction action) {
        return new Handler() {
            @Override
            public Map<String, Object> apply(final Map<String, String> p) {
                final Map<String, Object> extra = Collections.synchronizedMap(new LinkedHashMap<String, Object>());
                Map<String, Object> result = Params.action(p, new Edt.Action() {
                    @Override
                    public void run(Component c) throws Exception {
                        extra.putAll(action.run(c, p));
                    }
                });
                if (!"done".equals(result.get("status"))) {
                    return result;
                }
                Map<String, Object> answer = new LinkedHashMap<>(result);
                Object warning = result.get("warning");
                answer.putAll(extra);
                if (warning != null && extra.containsKey("warning")) {
                    answer.put("warning", extra.get("warning") + ". " + warning);
                }
                return answer;
            }
        };
    }

    private Operations() {
    }

    private static void read(String name, Handler handler) {
        OPS.put(name, new Operation(name, Kind.READ, handler));
    }

    private static void write(String name, Handler handler) {
        OPS.put(name, new Operation(name, Kind.WRITE, handler));
    }

    static Operation get(String name) {
        if (Config.isBlank(name)) {
            throw new SwingPilotException(400, Codes.INVALID_OPERATION, "op is required");
        }
        Operation op = OPS.get(name);
        if (op == null) {
            throw new SwingPilotException(400, Codes.INVALID_OPERATION, "unknown operation '" + name + "'. Operations: " + OPS.keySet());
        }
        return op;
    }

    /** Names of the operations of one kind, sorted. */
    static Set<String> names(Kind kind) {
        Set<String> names = new TreeSet<>();
        for (Operation op : OPS.values()) {
            if (op.kind == kind) {
                names.add(op.name);
            }
        }
        return Collections.unmodifiableSet(names);
    }
}
