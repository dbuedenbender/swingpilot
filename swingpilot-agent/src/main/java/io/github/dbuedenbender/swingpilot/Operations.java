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
import java.util.concurrent.Callable;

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
                InputOps.hover(c, p.get("mode"));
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
        write("expand", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                boolean expanded = Params.bool(p, "expanded", true);
                Actions.setExpanded(c, p.get("value"), p.get("index"), expanded);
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
        write("clearSelection", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                Actions.clearSelection(c);
            }
        }));
        write("drag", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return InputOps.drag(p);
            }
        });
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
        write("tableEdit", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                TableOps.edit(c, p);
            }
        }));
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
        write("tree", component(new ComponentAction() {
            @Override
            public void run(Component c, Map<String, String> p) {
                Actions.treeAction(c, p);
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
        write("window", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return WindowOps.windowAction(p);
            }
        });
        write("dialog", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return Dialogs.command(p);
            }
        });
        read("actionStatus", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return PendingActions.status(Params.req(p, "id"));
            }
        });
        read("idle", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                return Edt.idle();
            }
        });
        read("springContext", new Handler() {
            @Override
            public Map<String, Object> apply(final Map<String, String> p) {
                final int maxDepth = Params.intParam(p, "maxDepth", SpringContexts.DEFAULT_MAX_DEPTH, 1,
                        SpringContexts.MAX_DEPTH);
                final int maxObjects = Params.intParam(p, "maxObjects", SpringContexts.DEFAULT_MAX_OBJECTS, 1,
                        SpringContexts.MAX_OBJECTS);
                return Edt.query(new Callable<Map<String, Object>>() {
                    @Override
                    public Map<String, Object> call() {
                        return SpringContexts.find(maxDepth, maxObjects).toMap();
                    }
                });
            }
        });
        read("springBeans", new Handler() {
            @Override
            public Map<String, Object> apply(final Map<String, String> p) {
                final int maxDepth = Params.intParam(p, "maxDepth", SpringContexts.DEFAULT_MAX_DEPTH, 1,
                        SpringContexts.MAX_DEPTH);
                final int maxObjects = Params.intParam(p, "maxObjects", SpringContexts.DEFAULT_MAX_OBJECTS, 1,
                        SpringContexts.MAX_OBJECTS);
                final int limit = Params.intParam(p, "limit", SpringBeans.DEFAULT_LIMIT, 1, SpringBeans.MAX_LIMIT);
                final String filter = p.get("filter");
                final boolean includeSpring = Params.bool(p, "includeSpring", false);
                return Edt.query(new Callable<Map<String, Object>>() {
                    @Override
                    public Map<String, Object> call() {
                        return SpringBeans.list(filter, limit, includeSpring, maxDepth, maxObjects);
                    }
                });
            }
        });
        write("openScreen", new Handler() {
            @Override
            public Map<String, Object> apply(final Map<String, String> p) {
                final int maxDepth = Params.intParam(p, "maxDepth", SpringContexts.DEFAULT_MAX_DEPTH, 1,
                        SpringContexts.MAX_DEPTH);
                final int maxObjects = Params.intParam(p, "maxObjects", SpringContexts.DEFAULT_MAX_OBJECTS, 1,
                        SpringContexts.MAX_OBJECTS);
                String className = p.get("className");
                if (Config.isBlank(className)) {
                    className = p.get("class");
                }
                return OpenScreen.open(p.get("bean"), className, maxDepth, maxObjects);
            }
        });
        write("hotReload", new Handler() {
            @Override
            public Map<String, Object> apply(Map<String, String> p) {
                ScreenRebuild.Mode mode = ScreenRebuild.requestedMode(p);
                return HotReload.applyChanges(HotReload.parseClassList(p.get("classes")), null, mode);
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
