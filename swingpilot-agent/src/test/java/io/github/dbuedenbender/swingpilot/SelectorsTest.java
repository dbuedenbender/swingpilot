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

import org.junit.BeforeClass;
import org.junit.Test;

import java.awt.Component;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import javax.swing.JButton;
import javax.swing.JPanel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class SelectorsTest {

    private static Fixture f;

    @BeforeClass
    public static void build() throws Exception {
        f = Fixture.create();
    }

    private static List<Component> all(final String selector) {
        return Fixture.onEdt(new Callable<List<Component>>() {
            @Override
            public List<Component> call() {
                return Selectors.findAll(selector, Collections.singletonList(f.root));
            }
        });
    }

    private static Component one(String selector) {
        List<Component> hits = all(selector);
        assertEquals(selector + " -> " + hits, 1, hits.size());
        return hits.get(0);
    }

    private static void invalid(String selector) {
        try {
            all(selector);
            fail("accepted " + selector);
        } catch (SwingPilotException e) {
            assertEquals(selector, "INVALID_SELECTOR", e.code);
        }
    }

    @Test
    public void findsByNameExplicitlyAndAsABareWord() {
        assertSame(f.saveButton, one("name=saveButton"));
        assertSame(f.saveButton, one("saveButton"));
        assertEquals(0, all("name=missing").size());
    }

    @Test
    public void findsByTypeIncludingSuperclassesAndFullName() {
        assertSame(f.table, one("JTable"));
        assertSame(f.table, one("javax.swing.JTable"));
        assertSame(f.table, one("type=JTable"));
        // JCheckBox extends JToggleButton extends AbstractButton
        assertTrue(all("AbstractButton").contains(f.newsletter));
        assertTrue(all("JToggleButton").contains(f.newsletter));
    }

    @Test
    public void findsByTextAndNeverByPassword() {
        List<Component> save = all("text=Save");
        assertTrue(save.contains(f.saveButton));
        assertTrue("menu items are found although their menu is closed", save.contains(f.saveItem));
        assertSame(f.nameField, one("text=Ada"));
        assertSame(f.newsletter, one("text*=ewslet"));
        assertEquals("a password must not be matchable", 0, all("text=secret").size());
        assertEquals(0, all("text*=secr").size());
    }

    @Test
    public void findsIconButtonsByTooltipAndPaddedTextsTrimmed() {
        assertSame(f.functionKey, one("tooltip=Show help"));
        assertSame(f.saveButton, one("tooltip*=customer"));
        assertSame(f.functionKey, one("text=1"));
        assertSame(f.functionKey, one("text=1 "));
        assertTrue(Fixture.onEdt(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return Selectors.matchesSelf(f.functionKey, "tooltip=Show help")
                        && !Selectors.matchesSelf(f.saveButton, "tooltip=Show help");
            }
        }));
    }

    @Test
    public void groupsByTitledBorderServeAsScope() {
        assertSame(f.tabs.getComponentAt(0), one("title=Customer"));
        assertSame(f.tabs.getComponentAt(0), one("title*=Cust"));
        List<Component> inGroup = Fixture.onEdt(new Callable<List<Component>>() {
            @Override
            public List<Component> call() {
                return Selectors.findAll("JButton", Selectors.findAll("title=Customer", Collections.singletonList(f.root)));
            }
        });
        // JButton also matches the arrow buttons inside the combo box and the spinner (subclasses)
        assertTrue(inGroup.contains(f.saveButton));
        assertFalse("the function key lies outside the group", inGroup.contains(f.functionKey));
    }

    @Test
    public void findsByLabelWithAndWithoutColon() {
        assertSame(f.nameField, one("label=Name:"));
        assertSame(f.nameField, one("label=Name"));
        assertSame(f.password, one("label*=Pass"));
    }

    @Test
    public void findsByAccessibleNameAndRole() {
        assertTrue(all("accessible=Save").contains(f.saveButton));
        assertTrue(all("accessible=push button").contains(f.saveButton));
        assertTrue(all("accessible*=Newslet").contains(f.newsletter));
    }

    @Test
    public void rejectsInvalidSelectors() {
        invalid("");
        invalid("#saveButton");
        invalid(".primary");
        invalid("text=");
        invalid("JButton > JLabel");
    }

    @Test
    public void nthPicksAMatchAndExplainsWhatExists() {
        List<Component> buttons = all("JButton");
        assertTrue(buttons.size() >= 1);
        assertSame(buttons.get(buttons.size() - 1), Selectors.pickMatch("JButton", buttons, "last"));
        assertSame(buttons.get(0), Selectors.pickMatch("JButton", buttons, null));
        try {
            Selectors.pickMatch("JButton", buttons, "99");
            fail();
        } catch (SwingPilotException e) {
            assertEquals("NODE_NOT_FOUND", e.code);
            assertTrue(e.getMessage(), e.getMessage().contains("JButton name=saveButton \"Save\""));
        }
        for (String bad : new String[]{"x", "-1"}) {
            try {
                Selectors.pickMatch("JButton", buttons, bad);
                fail(bad);
            } catch (SwingPilotException e) {
                assertEquals("INVALID_SELECTOR", e.code);
            }
        }
        try {
            Selectors.pickMatch("JButton", Collections.<Component>emptyList(), null);
            fail();
        } catch (SwingPilotException e) {
            assertEquals(404, e.status);
            assertEquals("JButton", e.details.get("selector"));
            assertEquals(0, e.details.get("matches"));
            assertTrue(e.details.containsKey("candidates"));
        }
        assertEquals("uid=c1", Selectors.normalize("uid=c1"));
    }

    @Test
    public void pathsUseTypeAndIndexAndMenuItemsGoThroughTheirMenu() {
        String path = Fixture.onEdt(new Callable<String>() {
            @Override
            public String call() {
                return Selectors.path(f.saveButton);
            }
        });
        assertTrue(path, path.startsWith("JPanel[0]/JTabbedPane["));
        assertTrue(path, path.endsWith("/JButton[7]"));
        String item = Fixture.onEdt(new Callable<String>() {
            @Override
            public String call() {
                return Selectors.path(f.saveItem);
            }
        });
        assertEquals("JPanel[0]/JMenuBar[0]/JMenu[0]/JMenuItem[0]", item);
    }

    @Test
    public void anonymousClassesUseTheirNamedSuperclass() {
        JButton anonymous = new JButton() {
            private static final long serialVersionUID = 1L;
        };
        assertEquals("JButton", Selectors.typeName(anonymous));
        assertEquals("JPanel", Selectors.typeName(new JPanel()));
    }

    private static List<Component> similar(final String selector) {
        return Fixture.onEdt(new Callable<List<Component>>() {
            @Override
            public List<Component> call() {
                return Selectors.similar(selector, Collections.singletonList(f.root));
            }
        });
    }

    @Test
    public void suggestsSimilarComponentsButNeverByPassword() {
        assertTrue(similar("text=save").contains(f.saveButton));
        assertTrue(similar("text*=SAVE").contains(f.saveItem));
        assertTrue(similar("name=savebutton").contains(f.saveButton));
        assertTrue("part of a longer name", similar("name=mainSaveButton2").contains(f.saveButton));
        assertTrue("a bare word often means the text", similar("news").contains(f.newsletter));
        assertTrue(similar("tooltip=show HELP").contains(f.functionKey));
        assertTrue(similar("title=customer").contains(f.tabs.getComponentAt(0)));
        assertTrue(similar("label=password").contains(f.password));
        for (String none : new String[]{"text=secret", "text=secre", "secret", "text=my secret password", "text=zzz",
                "JTree2", "accessible=save", "ref=JFrame[0]"}) {
            assertEquals(none, 0, similar(none).size());
        }
        String label = Selectors.candidates(similar("label=password"), 5).toString() + Selectors.describe(similar("label=password"), 5);
        assertFalse(label, label.contains("secret"));
    }

    @Test
    public void candidateTextsAreShortened() {
        StringBuilder log = new StringBuilder();
        for (int i = 0; i < 1000; i++) {
            log.append('x');
        }
        List<java.util.Map<String, Object>> candidates = Selectors.candidates(
                Collections.<Component>singletonList(new javax.swing.JTextArea(log.toString())), 5);
        assertEquals(log.substring(0, 60) + "...", candidates.get(0).get("text"));
    }

    @Test
    public void invalidSelectorsNameEveryKind() {
        try {
            all("#css");
            fail();
        } catch (SwingPilotException e) {
            for (String kind : new String[]{"name=", "text=", "tooltip=", "title=", "accessible=", "label=", "*=", "ref=", "uid="}) {
                assertTrue(e.getMessage(), e.getMessage().contains(kind));
            }
        }
    }
}
