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

import io.github.dbuedenbender.swingpilot.internal.Json;
import org.junit.BeforeClass;
import org.junit.Test;

import java.awt.Component;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class NodeInfoTest {

    private static Fixture f;

    @BeforeClass
    public static void build() throws Exception {
        f = Fixture.create();
    }

    private static Map<String, Object> info(final Component c) {
        return Fixture.onEdt(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                return NodeInfo.info(c);
            }
        });
    }

    @Test
    public void uidsAreStableAndOutlivePositionalRefs() {
        Map<String, Object> first = info(f.saveButton);
        Map<String, Object> second = info(f.saveButton);
        assertEquals(first.get("uid"), second.get("uid"));
        final String uid = String.valueOf(first.get("uid"));
        assertTrue(uid.startsWith("c"));

        java.util.List<Component> found = Fixture.onEdt(new Callable<java.util.List<Component>>() {
            @Override
            public java.util.List<Component> call() {
                return Selectors.findAll("uid=" + uid, Arrays.asList(f.root));
            }
        });
        assertSame(f.saveButton, found.get(0));

        ComponentRegistry.reset();
        try {
            Fixture.onEdt(new Callable<List<Component>>() {
                @Override
                public List<Component> call() {
                    return Selectors.findAll("uid=" + uid, Arrays.asList(f.root));
                }
            });
            fail("stale uid must not resolve");
        } catch (SwingPilotException e) {
            assertEquals(Codes.STALE_UID, e.code);
            assertEquals(uid, e.details.get("uid"));
        }
    }

    @Test
    public void iconOnlyButtonsReportIconMetadata() {
        javax.swing.ImageIcon icon = new javax.swing.ImageIcon(
                new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB), "save.png");
        final javax.swing.JButton button = new javax.swing.JButton(icon);
        Map<String, Object> info = info(button);
        Map<?, ?> iconInfo = (Map<?, ?>) info.get("icon");
        assertEquals("javax.swing.ImageIcon", iconInfo.get("class"));
        assertEquals("save.png", iconInfo.get("description"));
    }

    @Test
    public void treeLimitedReportsTruncation() {
        final javax.swing.JPanel panel = new javax.swing.JPanel();
        for (int i = 0; i < 10; i++) {
            panel.add(new javax.swing.JButton("b" + i));
        }
        Map<String, Object> tree = Fixture.onEdt(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                return TreeInfo.treeLimited(panel, false, 50, 5);
            }
        });
        assertEquals(true, tree.get("truncated"));
    }

    @Test
    public void passwordFieldsAreRedactedEverywhere() {
        Map<String, Object> m = info(f.password);
        assertEquals("***", m.get("text"));
        assertEquals(true, m.get("redacted"));
        assertEquals("Password:", m.get("label"));
        String tree = Fixture.onEdt(new Callable<String>() {
            @Override
            public String call() {
                return Json.write(TreeInfo.tree(f.root, true, 0, 50));
            }
        });
        assertFalse("the password leaked into the tree", tree.contains("secret"));
        assertTrue(tree.contains("\"redacted\":true"));
    }

    @Test
    public void buttonsAndTextFields() {
        Map<String, Object> button = info(f.saveButton);
        assertEquals("JButton", button.get("type"));
        assertEquals("javax.swing.JButton", button.get("class"));
        assertEquals("saveButton", button.get("name"));
        assertEquals("Save", button.get("text"));
        assertEquals("S", button.get("mnemonic"));
        assertEquals("Saves the customer", button.get("tooltip"));
        assertEquals("push button", button.get("accessibleRole"));
        assertEquals(false, button.get("disabled"));
        assertEquals("no window, so not on screen", false, button.get("visible"));
        assertNull(button.get("bounds"));

        Map<String, Object> name = info(f.nameField);
        assertEquals("Ada", name.get("text"));
        assertEquals(true, name.get("editable"));
        assertEquals("Name:", name.get("label"));
        assertTrue(String.valueOf(info(f.nameLabel).get("labelFor")).endsWith("JTextField[1]"));

        assertEquals(true, info(f.newsletter).get("selected"));
        assertEquals("ctrl pressed S", info(f.saveItem).get("accelerator"));
    }

    @Test
    public void comboShowsRenderedTexts() {
        Map<String, Object> m = info(f.country);
        assertEquals("DE", m.get("value"));
        assertEquals(Arrays.asList("DE", "AT"), m.get("items"));
        assertEquals(0, m.get("selectedIndex"));
    }

    @Test
    public void listShowsItemsAndSelection() {
        Map<String, Object> m = info(f.list);
        assertEquals(Arrays.asList("one", "two", "three"), m.get("items"));
        assertEquals(Arrays.asList(0, 2), m.get("selectedIndices"));
        assertEquals(Arrays.asList("one", "three"), m.get("selectedItems"));
        assertEquals(3, m.get("rowCount"));
    }

    @Test
    public void tableShowsRenderedCellsAndBooleansAsCheckBoxState() {
        Map<String, Object> m = info(f.table);
        assertEquals(Arrays.asList("#1001 | 2 | true", "#1002 | 10 | false"), m.get("items"));
        assertEquals(2, m.get("rowCount"));
        assertEquals(1, m.get("selectedIndex"));
        assertEquals("#1002 | 10 | false", m.get("selectedRow"));
        assertEquals(3, ((List<?>) m.get("columns")).size());
    }

    @Test
    public void treeShowsVisibleRowsWithIndentation() {
        Map<String, Object> m = info(f.tree);
        assertEquals(Arrays.asList("Root [expanded]", "  Child [expanded]", "    Leaf"), m.get("items"));
        assertEquals(2, m.get("selectedIndex"));
        assertEquals("Leaf", m.get("selectedItem"));
    }

    @Test
    public void valuesOfSpinnerSliderProgressAndTabs() {
        assertEquals("7", info(f.spinner).get("value"));
        Map<String, Object> slider = info(f.slider);
        assertEquals(3, slider.get("value"));
        assertEquals(10, slider.get("max"));
        assertEquals(0.25, (Double) info(f.progress).get("progress"), 1e-9);
        Map<String, Object> tabs = info(f.tabs);
        assertEquals(0, tabs.get("selectedIndex"));
        assertEquals(4, ((List<?>) tabs.get("tabs")).size());
        Map<String, Object> bar = info(f.menuBar);
        assertTrue(Json.write(bar.get("menus")), Json.write(bar.get("menus")).contains("\"items\":[\"Save\",\"Export >\"]"));
    }

    @Test
    public void compactTreeHidesInternalsAndFullTreeShowsThem() {
        String compact = Fixture.onEdt(new Callable<String>() {
            @Override
            public String call() {
                return Json.write(TreeInfo.tree(f.root, false, 0, 50));
            }
        });
        String full = Fixture.onEdt(new Callable<String>() {
            @Override
            public String call() {
                return Json.write(TreeInfo.tree(f.root, true, 0, 50));
            }
        });
        // a scroll pane's bars are JScrollPane.ScrollBar, a JScrollBar subclass
        assertFalse("scroll bars are internals", compact.contains("\"type\":\"ScrollBar\""));
        assertTrue(compact.contains("\"type\":\"JTable\""));
        assertTrue(full.contains("\"type\":\"ScrollBar\""));
        Map<?, ?> shallow = Fixture.onEdt(new Callable<Map<?, ?>>() {
            @Override
            public Map<?, ?> call() {
                return TreeInfo.tree(f.root, false, 0, 0);
            }
        });
        assertNull("maxDepth stops the recursion", shallow.get("children"));
    }

    @Test
    public void screenshotOfAComponentAndItsModes() throws Exception {
        byte[] png = Screenshots.screenshot(null, f.root, 0, 0, 100, 100, null);
        assertEquals((byte) 0x89, png[0]);
        assertEquals((byte) 0x89, Screenshots.screenshot(null, f.root, 0, 0, -1, -1, "paint")[0]);
        try {
            Screenshots.screenshot(null, f.root, 0, 0, -1, -1, "camera");
            fail();
        } catch (SwingPilotException e) {
            assertEquals("INVALID_VALUE", e.code);
        }
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            try {
                Screenshots.screenshot(null, f.root, 0, 0, -1, -1, "robot");
                fail();
            } catch (SwingPilotException e) {
                assertEquals("ACTION_FAILED", e.code);
            }
        }
    }

    /** As in legacy apps: header values instead of model names, and a combo box that shows names for ids. */
    @Test
    public void tablesShowHeaderTitlesAndComboRendererTexts() {
        Map<String, Object> m = Fixture.onEdt(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                javax.swing.JTable table = new javax.swing.JTable(new javax.swing.table.DefaultTableModel(
                        new Object[][]{{"HFG5", 2}, {"DIDP", 1}}, new Object[]{"MatrCode", "MatrMagrId"}));
                table.getColumnModel().getColumn(0).setHeaderValue("<html>Material<br>code</html>");
                table.getColumnModel().getColumn(1).setHeaderValue("Materialgroup");
                final String[] names = {"", "Plasticizer", "Fillers"};
                final javax.swing.JComboBox<String> combo = new javax.swing.JComboBox<>(names);
                table.getColumnModel().getColumn(1).setCellRenderer(new javax.swing.table.TableCellRenderer() {
                    @Override
                    public java.awt.Component getTableCellRendererComponent(javax.swing.JTable t, Object value,
                            boolean selected, boolean focus, int row, int column) {
                        combo.setSelectedIndex((Integer) value);
                        return combo;
                    }
                });
                Map<String, Object> info = NodeInfo.info(table);
                assertEquals(1, TableOps.column(table, "Materialgroup"));
                assertEquals(1, TableOps.column(table, "MatrMagrId"));
                return info;
            }
        });
        assertEquals(Arrays.asList("HFG5 | Fillers", "DIDP | Plasticizer"), m.get("items"));
        String columns = Json.write(m.get("columns"));
        assertTrue(columns, columns.contains("\"text\":\"Material code\",\"modelName\":\"MatrCode\""));
        assertTrue(columns, columns.contains("\"text\":\"Materialgroup\",\"modelName\":\"MatrMagrId\""));
    }

    /** A panel renderer with a label and an arrow button, and a header with a line break. */
    @Test
    public void compositeRenderersAndMultiLineHeaders() {
        Map<String, Object> m = Fixture.onEdt(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                javax.swing.JTable table = new javax.swing.JTable(new javax.swing.table.DefaultTableModel(
                        new Object[][]{{2}, {1}}, new Object[]{"MatrMagrId"}));
                table.getColumnModel().getColumn(0).setHeaderValue("Material\ngroup");
                final String[] names = {"", "Plasticizer", "Fillers"};
                final javax.swing.JPanel panel = new javax.swing.JPanel(new java.awt.BorderLayout());
                final javax.swing.JLabel label = new javax.swing.JLabel();
                panel.add(label, java.awt.BorderLayout.CENTER);
                panel.add(new javax.swing.JButton("v"), java.awt.BorderLayout.EAST);
                table.getColumnModel().getColumn(0).setCellRenderer(new javax.swing.table.TableCellRenderer() {
                    @Override
                    public java.awt.Component getTableCellRendererComponent(javax.swing.JTable t, Object value,
                            boolean selected, boolean focus, int row, int column) {
                        label.setText(names[(Integer) value]);
                        return panel;
                    }
                });
                return NodeInfo.info(table);
            }
        });
        assertEquals(Arrays.asList("Fillers", "Plasticizer"), m.get("items"));
        assertTrue(Json.write(m.get("columns")), Json.write(m.get("columns")).contains("\"text\":\"Material group\""));
    }

    @Test
    public void titledBordersGiveGroupsTheirCaption() {
        assertEquals("Customer", info(f.tabs.getComponentAt(0)).get("title"));
        assertNull(TreeInfo.borderTitle(f.saveButton));
        javax.swing.JPanel blank = new javax.swing.JPanel();
        blank.setBorder(javax.swing.BorderFactory.createTitledBorder(" "));
        assertNull("blank titles are no captions", TreeInfo.borderTitle(blank));
    }

    @Test
    public void rootPanePartNamesAreNoise() {
        assertTrue(TreeInfo.rootPanePartName("null.contentPane"));
        assertTrue(TreeInfo.rootPanePartName("mainFrame.glassPane"));
        assertFalse(TreeInfo.rootPanePartName("contentPanel"));
    }

    @Test
    public void rendererFallsBackToTheValueWhenItShowsNoText() {
        javax.swing.JLabel iconOnly = new javax.swing.JLabel();
        assertEquals("42", CellText.rendered(iconOnly, 42));
        assertEquals("", CellText.rendered(iconOnly, null));
        assertEquals("***", CellText.rendered(new javax.swing.JPasswordField("x"), "x"));
        assertEquals("abc", CellText.rendered(new javax.swing.JTextField("abc"), "ignored"));
        assertEquals("go", CellText.rendered(new javax.swing.JButton("go"), null));
        assertEquals("7", CellText.rendered(new javax.swing.JPanel(), 7));
    }

    @Test
    public void screenshotsPaintAndCrop() throws Exception {
        BufferedImage image = Fixture.onEdt(new Callable<BufferedImage>() {
            @Override
            public BufferedImage call() {
                return Screenshots.paint(f.root);
            }
        });
        assertEquals(600, image.getWidth());
        assertEquals(400, image.getHeight());
        BufferedImage cropped = Screenshots.crop(image, 10, 20, 100, 50);
        assertEquals(100, cropped.getWidth());
        assertEquals(50, cropped.getHeight());
        assertEquals(590, Screenshots.crop(image, 10, 0, -1, -1).getWidth());
        try {
            Screenshots.crop(image, 600, 0, -1, -1);
            fail();
        } catch (SwingPilotException e) {
            assertEquals("INVALID_VALUE", e.code);
        }
        byte[] png = Screenshots.png(cropped);
        assertEquals((byte) 0x89, png[0]);
        assertEquals('P', png[1]);
        try {
            Fixture.onEdt(new Callable<Object>() {
                @Override
                public Object call() {
                    return Screenshots.paint(new javax.swing.JLabel("no size"));
                }
            });
            fail();
        } catch (SwingPilotException e) {
            assertEquals("INVALID_VALUE", e.code);
        }
    }

    private static Map<String, Object> limited(final Component c, final int maxDepth, final int maxNodes) {
        return Fixture.onEdt(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                return TreeInfo.treeLimited(c, false, maxDepth, maxNodes);
            }
        });
    }

    @Test
    public void nodeLimitTellsWhetherLimitOrDepthEndedTheTree() {
        assertEquals(5, limited(f.root, 50, 5).get("nodeLimit"));
        Map<String, Object> depth = limited(f.root, 1, 2000);
        assertEquals(true, depth.get("truncated"));
        assertFalse(depth.containsKey("nodeLimit"));
        Map<String, Object> complete = limited(f.root, 50, 2000);
        assertFalse(complete.containsKey("truncated"));
        assertFalse(complete.containsKey("nodeLimit"));
    }

    private static List<Component> byUid(final Component c) {
        return Fixture.onEdt(new Callable<List<Component>>() {
            @Override
            public List<Component> call() {
                return Selectors.findAll("uid= " + ComponentRegistry.uid(c) + " ", Arrays.asList(f.root));
            }
        });
    }

    @Test
    public void uidOfAClosedMenusItemResolvesAndOfARemovedComponentIsStale() {
        assertEquals(Arrays.<Component>asList(f.saveItem), byUid(f.saveItem));
        try {
            byUid(new javax.swing.JButton("removed"));
            fail("not in a window");
        } catch (SwingPilotException e) {
            assertEquals(Codes.STALE_UID, e.code);
            assertTrue(String.valueOf(e.details.get("uid")).startsWith("c"));
            assertTrue(e.details.containsKey("hint"));
        }
    }

    /** A custom painted component as older applications have them. */
    private static final class Gauge extends javax.swing.JComponent implements javax.accessibility.Accessible {
        private static final long serialVersionUID = 1L;

        @Override
        public javax.accessibility.AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleJComponent() {
                    private static final long serialVersionUID = 1L;
                };
            }
            return accessibleContext;
        }
    }

    @Test
    public void viewUsesAccessibleNamesThatAddSomething() {
        Fixture.onEdt(new Callable<Object>() {
            @Override
            public Object call() {
                Gauge gauge = new Gauge();
                assertFalse(TreeInfo.interesting(gauge));
                gauge.getAccessibleContext().setAccessibleName("Pressure");
                assertEquals("Pressure", NodeInfo.ownAccessibleName(gauge));
                assertTrue(TreeInfo.interesting(gauge));
                assertNull("same as the text", NodeInfo.ownAccessibleName(f.saveButton));
                assertNull("same as the label", NodeInfo.ownAccessibleName(f.nameField));
                assertNull("the selected tab", NodeInfo.ownAccessibleName(f.tabs));
                javax.swing.JPasswordField password = new javax.swing.JPasswordField("secret");
                password.getAccessibleContext().setAccessibleName("PIN");
                assertNull(NodeInfo.ownAccessibleName(password));
                javax.swing.JScrollPane scroll = new javax.swing.JScrollPane();
                scroll.getAccessibleContext().setAccessibleName("Scroller");
                assertFalse(TreeInfo.interesting(scroll));
                return null;
            }
        });
    }
}
