def buildLog = new File(basedir, 'build.log')
assert buildLog.isFile() : 'build.log is missing'
def log = buildLog.text
assert log.count('Setup plan:') == 2 : log
assert log.count('Uninstall plan:') == 2 : log
assert log.contains('Setup complete.') : log
assert log.contains('Nothing to change; SwingPilot is already set up') : log
assert log.contains('Uninstall complete.') : log
assert log.contains('Nothing to remove; SwingPilot is not set up') : log

def home = new File(basedir, 'home')
assert !new File(home, '.swingpilot/swingpilot.jar').exists() : 'jar should be removed'
assert !new File(home, '.swingpilot/swingpilot-setup.json').exists() : 'state should be removed'
assert !new File(home, '.swingpilot').exists() : 'install folder should be removed'
assert !new File(home, '.config/opencode/opencode.json').exists() : 'created OpenCode config should be removed'

def claudeCode = new File(home, '.claude.json').getText('UTF-8')
assert claudeCode.contains('"theme": "dark"') : claudeCode
assert claudeCode.contains('"other"') : claudeCode
assert !claudeCode.contains('"swingpilot"') : claudeCode

def cursor = new File(home, '.cursor/mcp.json').getText('UTF-8')
assert cursor.contains('"other"') : cursor
assert !cursor.contains('"swingpilot"') : cursor

def os = System.getProperty('os.name').toLowerCase(Locale.ROOT)
def claudeDesktop = os.startsWith('windows')
        ? new File(home, 'AppData/Roaming/Claude/claude_desktop_config.json')
        : os.startsWith('mac')
        ? new File(home, 'Library/Application Support/Claude/claude_desktop_config.json')
        : new File(home, '.config/Claude/claude_desktop_config.json')
def claudeDesktopText = claudeDesktop.getText('UTF-8')
assert claudeDesktopText.contains('"other"') : claudeDesktopText
assert !claudeDesktopText.contains('"swingpilot"') : claudeDesktopText

def codex = new File(home, '.codex/config.toml').getText('UTF-8')
assert codex.contains('# keep this comment') : codex
assert codex.contains('[mcp_servers.other]') : codex
assert !codex.contains('[mcp_servers.swingpilot]') : codex
