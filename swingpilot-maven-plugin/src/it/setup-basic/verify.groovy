def buildLog = new File(basedir, 'build.log')
assert buildLog.isFile() : 'build.log is missing'
def log = buildLog.text
assert log.contains('Setup plan:') : log
assert log.contains('Setup complete.') : log
assert log.contains('MCP server: copy to ') : log
assert log.contains('Claude Code: update ') : log
assert log.contains('Claude Desktop: update ') : log
assert log.contains('Cursor: update ') : log
assert log.contains('Codex: update ') : log
assert log.contains('OpenCode: create ') : log
assert log.contains('SWINGPILOT_URL') : log
assert !log.contains('test-token') : 'the token is masked in the preview'

def home = new File(basedir, 'home')
def jar = new File(home, '.swingpilot/swingpilot.jar')
assert jar.isFile() : 'MCP server jar was not copied'
assert jar.length() > 1000 : 'MCP server jar is empty'

def claudeCode = new File(home, '.claude.json')
def claudeText = claudeCode.getText('UTF-8')
assert claudeText.contains('"theme": "dark"') : claudeText
assert claudeText.contains('"other"') : claudeText
assert claudeText.contains('"swingpilot"') : claudeText
assert claudeText.contains('"type": "stdio"') : claudeText
assert claudeText.contains('"SWINGPILOT_URL": "http://127.0.0.1:8766"') : claudeText
assert claudeText.contains('"SWINGPILOT_TOKEN": "test-token"') : claudeText
assert new File(home, '.claude.json.bak').isFile() : 'Claude Code backup is missing'
assert new File(home, '.claude.json.bak').getText('UTF-8').contains('"other"')

def cursor = new File(home, '.cursor/mcp.json')
def cursorText = cursor.getText('UTF-8')
assert cursorText.contains('"mcpServers"') : cursorText
assert cursorText.contains('"other"') : cursorText
assert cursorText.contains('"swingpilot"') : cursorText
assert cursorText.contains('swingpilot.jar') : cursorText
assert cursorText.contains('test-token') : cursorText
assert new File(home, '.cursor/mcp.json.bak').isFile() : 'Cursor backup is missing'
assert !new File(home, '.cursor/mcp.json.bak').getText('UTF-8').contains('"swingpilot"')

def os = System.getProperty('os.name').toLowerCase(Locale.ROOT)
def claudeDesktop = os.startsWith('windows')
        ? new File(home, 'AppData/Roaming/Claude/claude_desktop_config.json')
        : os.startsWith('mac')
        ? new File(home, 'Library/Application Support/Claude/claude_desktop_config.json')
        : new File(home, '.config/Claude/claude_desktop_config.json')
def claudeDesktopText = claudeDesktop.getText('UTF-8')
assert claudeDesktopText.contains('"globalShortcut": "Ctrl+Space"') : claudeDesktopText
assert claudeDesktopText.contains('"other"') : claudeDesktopText
assert claudeDesktopText.contains('"swingpilot"') : claudeDesktopText
assert new File(claudeDesktop.parentFile, 'claude_desktop_config.json.bak').isFile()

def codex = new File(home, '.codex/config.toml')
def codexText = codex.getText('UTF-8')
assert codexText.contains('# keep this comment') : codexText
assert codexText.contains('[mcp_servers.other]') : codexText
assert codexText.contains('[mcp_servers.swingpilot]') : codexText
assert codexText.contains('[mcp_servers.swingpilot.env]') : codexText
assert codexText.contains('SWINGPILOT_URL = "http://127.0.0.1:8766"') : codexText
assert codexText.contains('SWINGPILOT_TOKEN = "test-token"') : codexText
assert !codexText.contains('old-java') : codexText
assert new File(home, '.codex/config.toml.bak').isFile() : 'Codex backup is missing'

def opencode = new File(home, '.config/opencode/opencode.json')
def opencodeText = opencode.getText('UTF-8')
assert opencodeText.contains('"servers"') : opencodeText
assert opencodeText.contains('"swingpilot"') : opencodeText
assert opencodeText.contains('"type": "local"') : opencodeText
assert opencodeText.contains('"environment"') : opencodeText
assert opencodeText.contains('swingpilot.jar') : opencodeText
assert !new File(opencode.parentFile, 'opencode.json.bak').exists() : 'new file needs no backup'

def state = new File(home, '.swingpilot/swingpilot-setup.json')
assert state.isFile() : 'setup state is missing'
assert state.getText('UTF-8').contains('opencode') : state.getText('UTF-8')
