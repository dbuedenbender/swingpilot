def home = new File(basedir, 'home')
home.mkdirs()
def write = { File file, String text ->
    file.parentFile.mkdirs()
    file.setText(text, 'UTF-8')
}
def os = System.getProperty('os.name').toLowerCase(Locale.ROOT)
def claudeDesktop = os.startsWith('windows')
        ? new File(home, 'AppData/Roaming/Claude/claude_desktop_config.json')
        : os.startsWith('mac')
        ? new File(home, 'Library/Application Support/Claude/claude_desktop_config.json')
        : new File(home, '.config/Claude/claude_desktop_config.json')
write(new File(home, '.claude.json'),
        '{"theme":"dark","mcpServers":{"other":{"command":"other-server","args":[]}}}')
write(new File(home, '.cursor/mcp.json'),
        '{"mcpServers":{"other":{"command":"other-server","args":[]}}}')
write(claudeDesktop,
        '{"globalShortcut":"Ctrl+Space","mcpServers":{"other":{"command":"other-server","args":[]}}}')
write(new File(home, '.codex/config.toml'),
        '# keep this comment\n[mcp_servers.other]\ncommand = "other-server"\nargs = []\n\n'
        + '[mcp_servers.swingpilot]\ncommand = "old-java"\n')
// OpenCode has no configuration yet; setup creates it.
