/*
 * Copyright 2026 SwingPilot contributors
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

import org.junit.After;
import org.junit.Test;

import java.awt.Component;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class FieldInfoTest {

    interface Showing {
        boolean isShowing();
    }

    static final class ShowField extends JTextField implements Showing {
        private static final long serialVersionUID = 1L;

        ShowField(String text) {
            super(text);
        }

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    static final class ShowPassword extends JPasswordField implements Showing {
        private static final long serialVersionUID = 1L;

        ShowPassword(String text) {
            super(text);
        }

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    static final class FormPanel extends JPanel {
        private static final long serialVersionUID = 1L;
        private final JTextField txtEmail = new JTextField(10);
        private final JPasswordField txtPassword = new JPasswordField(10);
        private final JButton saveButton = new JButton("Save");

        FormPanel() {
            add(txtEmail);
            add(txtPassword);
            add(saveButton);
        }
    }

    static final class TextPanel extends JPanel implements Showing {
        private static final long serialVersionUID = 1L;
        private final JTextField txtEmail = new ShowField("");
        private final JPasswordField txtPassword = new ShowPassword("");

        TextPanel() {
            add(txtEmail);
            add(txtPassword);
        }

        @Override
        public boolean isShowing() {
            return true;
        }
    }

    static final class OuterPanel {
        private final JTextField outerField = new JTextField(10);

        Component build() {
            JPanel anonymous = new JPanel() {
                private static final long serialVersionUID = 1L;

                {
                    add(outerField);
                }
            };
            return outerField;
        }
    }

    @After
    public void clear() {
        DenyList.setDenyPatterns(Collections.<String>emptyList());
        FieldInfo.clearCache();
    }

    private static Map<String, Component> fields(final FormPanel panel) {
        return Fixture.onEdt(new Callable<Map<String, Component>>() {
            @Override
            public Map<String, Component> call() {
                FieldInfo.clearCache();
                Map<String, Component> map = new LinkedHashMap<String, Component>();
                map.put("panel", panel);
                map.put("txtEmail", panel.txtEmail);
                map.put("txtPassword", panel.txtPassword);
                map.put("saveButton", panel.saveButton);
                return map;
            }
        });
    }

    @Test
    public void findsPrivateFieldsOfParentContainersAndEnclosingInstances() {
        final FormPanel panel = Fixture.onEdt(new Callable<FormPanel>() {
            @Override
            public FormPanel call() {
                return new FormPanel();
            }
        });
        Map<String, Component> components = fields(panel);
        for (String name : new String[]{"txtEmail", "txtPassword", "saveButton"}) {
            final Component c = components.get(name);
            FieldInfo.Info info = Fixture.onEdt(new Callable<FieldInfo.Info>() {
                @Override
                public FieldInfo.Info call() {
                    return FieldInfo.find(c);
                }
            });
            assertTrue(name + " not found", info.found());
            assertEquals(name, info.field);
            assertEquals(FormPanel.class.getName(), info.className);
            assertEquals(FormPanel.class.getSimpleName(), info.simpleClassName);
            assertEquals("FormPanel." + name, info.selectorValue());
        }

        final OuterPanel outer = Fixture.onEdt(new Callable<OuterPanel>() {
            @Override
            public OuterPanel call() {
                OuterPanel o = new OuterPanel();
                o.build();
                return o;
            }
        });
        FieldInfo.Info info = Fixture.onEdt(new Callable<FieldInfo.Info>() {
            @Override
            public FieldInfo.Info call() {
                FieldInfo.clearCache();
                return FieldInfo.find(outer.outerField);
            }
        });
        assertTrue("field of enclosing instance not found", info.found());
        assertEquals("outerField", info.field);
        assertEquals(OuterPanel.class.getName(), info.className);
    }

    @Test
    public void componentsWithoutAFieldReportNone() {
        final javax.swing.JPanel panel = Fixture.onEdt(new Callable<javax.swing.JPanel>() {
            @Override
            public javax.swing.JPanel call() {
                JPanel p = new JPanel();
                p.add(new JTextField("no field"));
                return p;
            }
        });
        FieldInfo.Info info = Fixture.onEdt(new Callable<FieldInfo.Info>() {
            @Override
            public FieldInfo.Info call() {
                FieldInfo.clearCache();
                return FieldInfo.find(panel.getComponent(0));
            }
        });
        assertFalse(info.found());
        assertNull(info.error);
        assertNull(info.field);
        assertNull(info.className);
    }

    @Test
    public void fieldSelectorMatchesNameAndQualifiedClassName() {
        final FormPanel panel = Fixture.onEdt(new Callable<FormPanel>() {
            @Override
            public FormPanel call() {
                return new FormPanel();
            }
        });
        final Map<String, Component> components = fields(panel);
        List<String> selectors = Arrays.asList(
                "field=txtEmail",
                "field=FormPanel.txtEmail",
                "field=" + FormPanel.class.getName() + ".txtEmail",
                "field=FieldInfoTest$FormPanel.txtEmail",
                "field=FieldInfoTest.FormPanel.txtEmail");
        for (final String selector : selectors) {
            List<Component> found = Fixture.onEdt(new Callable<List<Component>>() {
                @Override
                public List<Component> call() {
                    return Selectors.findAll(selector, Collections.singletonList((Component) panel));
                }
            });
            assertEquals(selector, 1, found.size());
            assertSame(selector, components.get("txtEmail"), found.get(0));
        }
        final List<Component> none = Fixture.onEdt(new Callable<List<Component>>() {
            @Override
            public List<Component> call() {
                return Selectors.findAll("field=OtherPanel.txtEmail", Collections.singletonList((Component) panel));
            }
        });
        assertTrue(none.isEmpty());
        assertEquals("field=FormPanel.txtEmail", Selectors.normalize("field=FormPanel.txtEmail"));
        assertTrue(Fixture.onEdt(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return Selectors.matchesSelf(components.get("txtEmail"), "field=FormPanel.txtEmail")
                        && !Selectors.matchesSelf(components.get("txtPassword"), "field=FormPanel.txtEmail");
            }
        }));
    }

    @Test
    public void nodeViewAndTextShowFieldAndApplicationClass() {
        final FormPanel panel = Fixture.onEdt(new Callable<FormPanel>() {
            @Override
            public FormPanel call() {
                return new FormPanel();
            }
        });
        final Map<String, Component> components = fields(panel);
        Map<String, Object> node = Fixture.onEdt(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                return NodeInfo.info(components.get("txtEmail"));
            }
        });
        assertEquals("txtEmail", node.get("field"));
        assertEquals(FormPanel.class.getName(), node.get("fieldClass"));
        assertFalse(node.containsKey("fieldError"));

        String tree = Fixture.onEdt(new Callable<String>() {
            @Override
            public String call() {
                return io.github.dbuedenbender.swingpilot.internal.Json.write(TreeInfo.tree(panel, false, 0, 50));
            }
        });
        assertTrue(tree, tree.contains("\"field\":\"txtEmail\""));
        assertTrue(tree, tree.contains("\"fieldClass\":\"" + FormPanel.class.getName() + "\""));

        final TextPanel textPanel = Fixture.onEdt(new Callable<TextPanel>() {
            @Override
            public TextPanel call() {
                return new TextPanel();
            }
        });
        String text = Fixture.onEdt(new Callable<String>() {
            @Override
            public String call() {
                return TextView.outline(textPanel, "panel", 50, 100);
            }
        });
        assertTrue(text, text.contains("field=TextPanel.txtEmail"));
        assertTrue(text, text.contains("field=TextPanel.txtPassword"));
    }

    @Test
    public void denyListAcceptsFieldPatterns() {
        final FormPanel panel = Fixture.onEdt(new Callable<FormPanel>() {
            @Override
            public FormPanel call() {
                return new FormPanel();
            }
        });
        final Map<String, Component> components = fields(panel);
        DenyList.setDenyPatterns(Arrays.asList("field=FormPanel.txtEmail", "field=txtPassword"));
        Fixture.onEdt(new Callable<Object>() {
            @Override
            public Object call() {
                try {
                    DenyList.checkDenied("email", components.get("txtEmail"));
                    fail("denied field must be rejected");
                } catch (SwingPilotException e) {
                    assertEquals("NODE_DENIED", e.code);
                    assertTrue(e.getMessage(), e.getMessage().contains("field=FormPanel.txtEmail"));
                }
                try {
                    DenyList.checkDenied("password", components.get("txtPassword"));
                    fail("denied field must be rejected");
                } catch (SwingPilotException e) {
                    assertEquals("NODE_DENIED", e.code);
                }
                DenyList.checkDenied("save", components.get("saveButton"));
                return null;
            }
        });
    }

    @Test
    public void resultIsCachedAndModuleErrorsNameTheOpenFlag() {
        final FormPanel panel = Fixture.onEdt(new Callable<FormPanel>() {
            @Override
            public FormPanel call() {
                return new FormPanel();
            }
        });
        final Component field = Fixture.onEdt(new Callable<Component>() {
            @Override
            public Component call() {
                return panel.txtEmail;
            }
        });
        FieldInfo.Info first = Fixture.onEdt(new Callable<FieldInfo.Info>() {
            @Override
            public FieldInfo.Info call() {
                FieldInfo.clearCache();
                return FieldInfo.find(field);
            }
        });
        FieldInfo.Info second = Fixture.onEdt(new Callable<FieldInfo.Info>() {
            @Override
            public FieldInfo.Info call() {
                return FieldInfo.find(field);
            }
        });
        assertSame("the lookup result is cached weakly per component", first, second);
        assertTrue(FieldInfo.SEARCH_LIMIT_NANOS <= 50L * 1000 * 1000);

        String error = FieldInfo.moduleErrorMessage(FormPanel.class, "txtEmail",
                new RuntimeException("module demo does not open demo.ui"));
        assertTrue(error, error.contains("Java module system"));
        assertTrue(error, error.contains("txtEmail"));
        assertTrue(error, error.contains(FormPanel.class.getName()));
        assertTrue(error, error.contains("--add-opens"));
        assertTrue(error, error.contains("=ALL-UNNAMED"));
    }
}
