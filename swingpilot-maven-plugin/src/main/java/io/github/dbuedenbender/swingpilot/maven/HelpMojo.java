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
package io.github.dbuedenbender.swingpilot.maven;

import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.descriptor.MojoDescriptor;
import org.apache.maven.plugin.descriptor.Parameter;
import org.apache.maven.plugin.descriptor.PluginDescriptor;
import org.apache.maven.plugins.annotations.Mojo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Display help information on the SwingPilot Maven plugin: every goal and every parameter with its description.
 * The goals and parameters come from the generated plugin descriptor, so goals added to this module show up here
 * without a separate help list.
 */
@Mojo(name = "help", requiresProject = false, threadSafe = true)
public class HelpMojo extends AbstractMojo {

    /** The Maven plugin descriptor (injected); used to list the goals and their parameters. */
    @org.apache.maven.plugins.annotations.Parameter(defaultValue = "${plugin}", readonly = true, required = true)
    private PluginDescriptor plugin;

    /** If true, show the type, default value, required flag and property expression of every parameter as well. */
    @org.apache.maven.plugins.annotations.Parameter(property = "detail", defaultValue = "false")
    private boolean detail;

    /** The goal to describe, for example {@code run}; when empty every goal is shown. */
    @org.apache.maven.plugins.annotations.Parameter(property = "goal")
    private String goal;

    /** Number of spaces per indentation level. */
    @org.apache.maven.plugins.annotations.Parameter(property = "indentSize", defaultValue = "2")
    private int indentSize;

    /** Maximum line length for wrapped descriptions. */
    @org.apache.maven.plugins.annotations.Parameter(property = "lineLength", defaultValue = "80")
    private int lineLength;

    @Override
    public void execute() throws MojoExecutionException {
        if (plugin == null) {
            throw new MojoExecutionException("The plugin descriptor was not injected; run this goal through Maven.");
        }
        String wanted = goal == null ? "" : goal.trim();
        if (!wanted.isEmpty()) {
            boolean found = false;
            for (MojoDescriptor mojo : mojos()) {
                if (wanted.equals(mojo.getGoal())) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                throw new MojoExecutionException("Unknown goal '" + wanted + "'. This plugin has these goals: "
                        + goalNames());
            }
        }
        String text = render();
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i == lines.length - 1 && lines[i].isEmpty()) {
                break;
            }
            getLog().info(lines[i]);
        }
    }

    /** Builds the complete help text for the current settings. */
    String render() {
        int indent = indent();
        int width = width();
        String prefix = plugin.getGoalPrefix();
        StringBuilder out = new StringBuilder();
        out.append(plugin.getName()).append(' ').append(plugin.getVersion()).append('\n');
        appendWrapped(out, plugin.getDescription(), 0, width);
        out.append('\n');

        String wanted = goal == null ? "" : goal.trim();
        List<MojoDescriptor> selected = new ArrayList<MojoDescriptor>();
        for (MojoDescriptor mojo : mojos()) {
            if (wanted.isEmpty() || wanted.equals(mojo.getGoal())) {
                selected.add(mojo);
            }
        }
        out.append("This plugin has ").append(selected.size())
                .append(selected.size() == 1 ? " goal:\n" : " goals:\n");
        for (MojoDescriptor mojo : selected) {
            out.append('\n').append(prefix).append(':').append(mojo.getGoal()).append('\n');
            appendWrapped(out, mojo.getDescription(), indent, width);
            List<Parameter> parameters = parametersOf(mojo);
            if (!parameters.isEmpty()) {
                out.append('\n').append(spaces(indent)).append("Available parameters:\n");
                for (Parameter parameter : parameters) {
                    out.append(spaces(indent * 2)).append(parameter.getName());
                    if (detail) {
                        appendDetails(out, parameter);
                    }
                    out.append('\n');
                    String description = parameter.getDescription();
                    if (description == null || description.trim().isEmpty()) {
                        description = "(no description)";
                    }
                    appendWrapped(out, description, indent * 3, width);
                }
            }
        }
        return out.toString();
    }

    private static void appendDetails(StringBuilder out, Parameter parameter) {
        out.append(" (type: ").append(parameter.getType());
        if (parameter.getDefaultValue() != null && !parameter.getDefaultValue().isEmpty()) {
            out.append(", default: ").append(parameter.getDefaultValue());
        }
        if (parameter.getExpression() != null && !parameter.getExpression().isEmpty()) {
            out.append(", property: ").append(parameter.getExpression());
        }
        if (parameter.isRequired()) {
            out.append(", required");
        }
        if (parameter.getAlias() != null && !parameter.getAlias().isEmpty()) {
            out.append(", alias: ").append(parameter.getAlias());
        }
        out.append(')');
    }

    private List<MojoDescriptor> mojos() {
        List<MojoDescriptor> mojos = plugin.getMojos();
        if (mojos == null) {
            return Collections.emptyList();
        }
        List<MojoDescriptor> sorted = new ArrayList<MojoDescriptor>(mojos);
        Collections.sort(sorted, new Comparator<MojoDescriptor>() {
            @Override
            public int compare(MojoDescriptor left, MojoDescriptor right) {
                return left.getGoal().compareTo(right.getGoal());
            }
        });
        return sorted;
    }

    private static List<Parameter> parametersOf(MojoDescriptor mojo) {
        List<Parameter> parameters = new ArrayList<Parameter>();
        if (mojo.getParameters() == null) {
            return parameters;
        }
        for (Parameter parameter : mojo.getParameters()) {
            if ("plugin".equals(parameter.getName()) || !parameter.isEditable()) {
                continue;
            }
            parameters.add(parameter);
        }
        Collections.sort(parameters, new Comparator<Parameter>() {
            @Override
            public int compare(Parameter left, Parameter right) {
                return left.getName().compareTo(right.getName());
            }
        });
        return parameters;
    }

    private String goalNames() {
        StringBuilder names = new StringBuilder();
        for (MojoDescriptor mojo : mojos()) {
            if (names.length() > 0) {
                names.append(", ");
            }
            names.append(mojo.getGoal());
        }
        return names.toString();
    }

    private int indent() {
        return indentSize < 1 ? 2 : indentSize;
    }

    private int width() {
        return lineLength < 20 ? 80 : lineLength;
    }

    private static String spaces(int count) {
        StringBuilder out = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            out.append(' ');
        }
        return out.toString();
    }

    private static void appendWrapped(StringBuilder out, String text, int indent, int width) {
        if (text == null) {
            return;
        }
        String normalized = text.replaceAll("\\s+", " ").trim();
        if (normalized.isEmpty()) {
            return;
        }
        String pad = spaces(indent);
        int available = Math.max(10, width - indent);
        StringBuilder line = new StringBuilder();
        for (String word : normalized.split(" ")) {
            if (line.length() > 0 && line.length() + 1 + word.length() > available) {
                out.append(pad).append(line).append('\n');
                line.setLength(0);
            }
            if (line.length() > 0) {
                line.append(' ');
            }
            line.append(word);
        }
        if (line.length() > 0) {
            out.append(pad).append(line).append('\n');
        }
    }
}
